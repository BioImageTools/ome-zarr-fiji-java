/*-
 * #%L
 * OME-Zarr extras for Fiji
 * %%
 * Copyright (C) 2022 - 2026 SciJava developers
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */
package ome.zarr.fiji.read;

import org.scijava.Context;
import org.scijava.ui.UIService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import com.google.gson.JsonSyntaxException;

import bdv.cache.SharedQueue;
import bdv.util.BdvHandle;
import bdv.viewer.SourceAndConverter;
import ij.IJ;
import ij.gui.YesNoCancelDialog;
import ome.zarr.imglib2.PyramidBackend;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.CellCacheConfig;
import ome.zarr.imglib2.ReadOptions;
import ome.zarr.imglib2.metadata.AxisCalibration;
import ome.zarr.imglib2.s3.exceptions.AwsProfileNotFoundException;
import ome.zarr.imglib2.exceptions.MultiImageDatasetException;
import ome.zarr.imglib2.exceptions.NotAMultiscaleImageException;
import ome.zarr.imglib2.exceptions.SingleArrayAxesUnknownException;
import ome.zarr.fiji.bdv.PyramidalBdv;
import ome.zarr.fiji.ij.PyramidalDataset;
import ome.zarr.fiji.plugins.ActiveViewerService;
import ome.zarr.fiji.plugins.PyramidalService;
import ome.zarr.fiji.read.exceptions.NonExistingResolutionLevelException;
import ome.zarr.fiji.util.BdvUtils;
import ome.zarr.imglib2.exceptions.ReaderLibraryUnavailableException;
import ome.zarr.imglib2.util.ZarrUtils;
import ome.zarr.imglib2.s3.exceptions.S3SupportUnavailableException;
import ome.zarr.imglib2.exceptions.StoreAccessException;
import ome.zarr.imglib2.exceptions.UnsupportedOmeVersionException;
import ome.zarr.imglib2.exceptions.ZipArchiveUnsupportedException;

/**
 * Backend-agnostic handle on an OME-Zarr dataset.
 * Given a {@link URI} location, a {@link PyramidBackend} and an optional
 * preferred resolution width, it reads a {@link PyramidContents} and
 * opens it in ImageJ (as a {@link PyramidalDataset}) or in BigDataViewer (as a
 * {@link PyramidalBdv}, registered in both cases with the {@link PyramidalService} lifecycle).
 * <p>
 * The preferred width applies to {@link #showInImageJ()} only, which shows one
 * resolution level at a time: it picks that level and, when not even the coarsest
 * one is narrow enough, asks the user for confirmation before opening it anyway.
 * {@link #showInImageJ(int)} opens the level its caller named, and
 * BigDataViewer displays all levels and streams them lazily.
 * <p>
 * Independently of the width, every display path refuses to show an image whose
 * calibration is a placeholder ({@link PyramidContents#hasPlaceholderCalibration()})
 * unless the user confirms.
 */
public class OmeZarr
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	private static final String CONFIRM_DIALOG_TITLE = "Open this OME-Zarr image anyway?";

	private static final String CANNOT_OPEN_MESSAGE_PREFIX = "Could not open the dataset at: ";

	private final URI inputUri;

	private final Context context;

	private final PyramidBackend backend;

	private boolean readAnywayOffered;

	private UnaryOperator< String > backendSuggestion;

	private Integer preferredMaxWidth;

	private Consumer< String > errorHandler;

	private final Predicate< String > openAnywayConfirmation;

	private SharedQueue sharedQueue;

	private ReadOptions readOptions = new ReadOptions();

	private PyramidContents< ? > cachedContents;

	/**
	 * The OME-Zarr at {@code inputUri} with an explicit backend.
	 * Will select highest resolution level and report failures via {@code IJ::error}.
	 * {@link #withPreferredMaxWidth} and {@link #withErrorHandler} change that.
	 *
	 * @param inputUri the location of the OME-Zarr dataset
	 * @param context the SciJava context to get services from
	 * @param backend the backend used to read the dataset
	 */
	public OmeZarr( final URI inputUri, final Context context, final PyramidBackend backend )
	{
		this( inputUri, context, backend, null, IJ::error, OmeZarr::confirmWithDialog );
	}

	/**
	 * The OME-Zarr at {@code inputUri} with every setting given explicitly.
	 *
	 * @param inputUri the location of the OME-Zarr dataset
	 * @param context the SciJava context to get services from
	 * @param backend the backend used to read the dataset
	 * @param preferredMaxWidth the highest-resolution level that is still no wider
	 *   than this is opened in ImageJ, or {@code null} for the highest resolution
	 * @param errorHandler receives a user-facing message when opening fails
	 * @param openAnywayConfirmation asked whether to open an image that has something
	 *   wrong with it after all. The public constructor passes a modal (modified)
	 *   {@link YesNoCancelDialog}, tests may pass a non-interactive one.
	 */
	OmeZarr( final URI inputUri, final Context context, final PyramidBackend backend,
			final Integer preferredMaxWidth, final Consumer< String > errorHandler,
			final Predicate< String > openAnywayConfirmation )
	{
		this.inputUri = inputUri;
		this.context = context;
		this.backend = backend;
		this.preferredMaxWidth = preferredMaxWidth;
		this.errorHandler = errorHandler;
		this.openAnywayConfirmation = openAnywayConfirmation;
	}

	/**
	 * A copy of {@code other} for the {@code with...} methods to change one setting
	 * of. It does not share {@code other}'s cached {@link PyramidContents}.
	 */
	private OmeZarr( final OmeZarr other )
	{
		this( other.inputUri, other.context, other.backend, other.preferredMaxWidth, other.errorHandler,
				other.openAnywayConfirmation );
		sharedQueue = other.sharedQueue;
		readOptions = other.readOptions;
		readAnywayOffered = other.readAnywayOffered;
		backendSuggestion = other.backendSuggestion;
		cachedContents = null;
	}

	/**
	 * A copy of this that opens in ImageJ at the given preferred width. The copy
	 * reads on its own, it does not share this one's cached {@link PyramidContents}.
	 *
	 * @param preferredMaxWidth the highest-resolution level that is still no wider
	 *   than this is opened in ImageJ, or {@code null} for the highest resolution
	 * @return the copy
	 */
	public OmeZarr withPreferredMaxWidth( final Integer preferredMaxWidth )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.preferredMaxWidth = preferredMaxWidth;
		return copy;
	}

	/**
	 * A copy of this that reads its images with {@code cellCacheConfig}, see
	 * {@link ReadOptions#withCellCacheConfig(CellCacheConfig)}. The copy reads them
	 * anew rather than reusing the {@link PyramidContents} this one has already read.
	 *
	 * @param cellCacheConfig see {@link ReadOptions#withCellCacheConfig(CellCacheConfig)}
	 * @return the copy
	 */
	public OmeZarr withCellCacheConfig( final CellCacheConfig cellCacheConfig )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.readOptions = readOptions.withCellCacheConfig( cellCacheConfig );
		return copy;
	}

	/**
	 * A copy of this that reports failures to the given sink. The copy reads on
	 * its own, it does not share this one's cached {@link PyramidContents}.
	 *
	 * @param errorHandler receives a user-facing message when opening fails
	 * @return the copy
	 */
	public OmeZarr withErrorHandler( final Consumer< String > errorHandler )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.errorHandler = errorHandler;
		return copy;
	}

	/**
	 * A copy of this whose {@link #showInBdv()} loads through {@code sharedQueue}, e.g. to share
	 * fetcher threads and priorities with other images, see
	 * {@link PyramidalBdv#PyramidalBdv(Context, PyramidContents, SharedQueue)}. The copy reads on
	 * its own, it does not share this one's cached {@link PyramidContents}.
	 *
	 * @param sharedQueue the queue that loads the chunks for BigDataViewer, which the caller keeps
	 *   ownership of, or {@code null} for a queue of the image's own
	 * @return the copy
	 */
	public OmeZarr withSharedQueue( final SharedQueue sharedQueue )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.sharedQueue = sharedQueue;
		return copy;
	}

	/**
	 * A copy of this that, when the dataset declares an OME-Zarr version the backend
	 * does not support, asks the user whether to read that dataset anyway, and if so reads it
	 * {@link ReadOptions#withAnyOmeVersionAccepted() even though it is unsupported}. Without this, the
	 * unsupported version is reported as an error.
	 *
	 * @param readAnywayOffered {@code false} for unattended callers, which must not wait for a dialog
	 * @return the copy
	 */
	public OmeZarr withReadAnywayOffered( final boolean readAnywayOffered )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.readAnywayOffered = readAnywayOffered;
		return copy;
	}

	/**
	 * A copy of this that, when the dataset declares an OME-Zarr version the backend
	 * does not support, recommends switching to the backend, which {@code backendSuggestion}
	 * names.
	 *
	 * @param backendSuggestion maps the declared version to the display name of
	 *   another installed backend that supports it, or to {@code null} if there is
	 *   none. {@code null} never recommends switching.
	 * @return the copy
	 */
	public OmeZarr withBackendSuggestion( final UnaryOperator< String > backendSuggestion )
	{
		final OmeZarr copy = new OmeZarr( this );
		copy.backendSuggestion = backendSuggestion;
		return copy;
	}

	/**
	 * @return the OME-Zarr location this was configured for
	 */
	public URI uri()
	{
		return inputUri;
	}

	/**
	 * @return the SciJava context this gets its services from
	 */
	public Context context()
	{
		return context;
	}

	/**
	 * The sink this reports failures through.
	 * <ul>
	 *     <li>{@code IJ::error} for the interactive paths</li>
	 *     <li>a capturing handler in tests and headless callers</li>
	 * </ul>
	 *
	 * @return the sink for user-facing messages when opening fails
	 */
	public Consumer< String > errorHandler()
	{
		return errorHandler;
	}

	/**
	 * Reads (once, then caches) the {@link PyramidContents} for the configured
	 * location using the configured {@link PyramidBackend}.
	 */
	// java:S1452: the wildcard is intentional. The pixel type is only known once
	// the data is read, and callers use only type-independent members of the
	// returned PyramidContents; making this generic would push the
	// wildcard onto every use site.
	@SuppressWarnings( "java:S1452" )
	public PyramidContents< ? > readContents()
	{
		if ( cachedContents == null )
		{
			final PyramidContents< ? > contents = backend.read( inputUri, readOptions );
			cachedContents = contents;
			logDimensions( contents );
		}
		return cachedContents;
	}

	/**
	 * Logs, at debug level, the full-resolution extent along every OME-Zarr axis
	 * (x, y, z, c, t) plus the number of resolution levels. Axes that are not
	 * present in the dataset are reported as {@code absent}.
	 */
	private void logDimensions( final PyramidContents< ? > contents )
	{
		if ( !logger.isDebugEnabled() )
			return;
		logger.debug( "Pyramid contents of {}:\n{}", inputUri, contents );
	}

	/**
	 * Opens the dataset in ImageJ as a {@link PyramidalDataset} at the preferred
	 * resolution level, shown via the {@code UIService}. A location pointing at a
	 * single resolution level opens as a one-level dataset.
	 * <p>
	 * When no level is narrow enough for the preferred width — which is always the
	 * case for a single-level location that is too wide — the coarsest level is
	 * offered instead and opened only if the user confirms.
	 *
	 * @return the opened {@link PyramidalDataset}, or {@code null} if reading
	 *   failed or the user declined to open the image
	 */
	// NB: the return value is for API and script users
	public PyramidalDataset showInImageJ()
	{
		return openPyramidImage(
				() -> {
					final PyramidContents< ? > contents = readContents();
					if ( uncalibratedAndDeclined( contents ) )
						return null;
					final int suggestedLevel = contents.suggestResolutionLevel( preferredMaxWidth );
					if ( suggestedLevel != PyramidContents.NO_MATCHING_LEVEL )
						return showAsDataset( contents, suggestedLevel );
					if ( confirmOpeningSmallestLevel( contents ) )
						return showAsDataset( contents, contents.smallestResolutionLevel() );
					return null;
				} );
	}

	/**
	 * Whether the image must not be shown: {@code true} only when its calibration is
	 * a placeholder (see {@link PyramidContents#hasPlaceholderCalibration()}) and the
	 * user declined to open it anyway.
	 * <p>
	 * Every display path asks this, because the invented scale and unit belong to
	 * the dataset rather than to the resolution level or the viewer: they mislead in
	 * BigDataViewer exactly as much as in ImageJ.
	 */
	private boolean uncalibratedAndDeclined( final PyramidContents< ? > contents )
	{
		if ( !contents.hasPlaceholderCalibration() )
			return false;
		final boolean openAnyway = openAnywayConfirmation.test( uncalibratedMessage() );
		logger.info( "{} has no scale or unit of its own. Opening it anyway: {}.", inputUri, openAnyway );
		return !openAnyway;
	}

	/** The confirmation text for an image whose scale and unit are placeholders. */
	private String uncalibratedMessage()
	{
		return "This image has no calibration.\n\r\n"
				+ "Location: " + inputUri + "\n\r\n"
				+ "It is a single resolution level, and no parent OME-Zarr group states the size of a pixel or "
				+ "the unit to measure it in." + "\n\r\n"
				+ "Every axis would be reported as 1.0 with no unit, which looks the "
				+ "same as a genuinely unit-spaced image: measurements would be in pixels.\n\r\n"
				+ "Open it anyway?\n\r\n"
				+ "Opening the parent OME-Zarr group up in the hierarchy instead may give you the real calibration.";
	}

	/**
	 * Asks the user whether to open the coarsest level even though it is wider than
	 * the preferred width, which is the situation when
	 * {@link PyramidContents#suggestResolutionLevel} finds no matching level.
	 */
	private boolean confirmOpeningSmallestLevel( final PyramidContents< ? > contents )
	{
		final long width = contents.sizeAlongAxis( AxisCalibration.X, contents.smallestResolutionLevel() );
		final boolean openAnyway = openAnywayConfirmation.test( oversizeMessage( contents, width ) );
		logger.info( "No resolution level of {} is as narrow as the preferred maximum of {}, the coarsest one is {} "
				+ "pixels wide. Opening it anyway: {}.", inputUri, preferredMaxWidth, width, openAnyway );
		return openAnyway;
	}

	/**
	 * Opens the resolution level at {@code resolutionLevel} index as a new ImageJ dataset.
	 * Index 0 is the highest resolution; each increment is the next coarser level.
	 * <p>
	 * Multiple calls — whether at the same or different level indices — each produce a separate
	 * ImageJ {@code Dataset} (and a separate window), but all of them are backed by the same
	 * {@link ome.zarr.imglib2.PyramidContents} object: the cached cell images
	 * and volatile images are the single source of truth and are never read more than once
	 * per resolution level.
	 * <p>
	 * No level is selected here — the caller has already chosen one — so the
	 * preferred width does not apply and the named level is opened without asking.
	 *
	 * @param resolutionLevel 0-based index into the resolution pyramid
	 * @return the opened {@link PyramidalDataset}, or {@code null} if reading
	 *   failed, the level does not exist, or the user declined to open the image
	 */
	// NB: the return value is for API and script users
	public PyramidalDataset showInImageJ( final int resolutionLevel )
	{
		try
		{
			return openPyramidImage(
					() -> {
						final PyramidContents< ? > contents = readContents();
						if ( resolutionLevel < 0 || resolutionLevel >= contents.numResolutionLevels() )
							throw new NonExistingResolutionLevelException( resolutionLevel, contents.numResolutionLevels() );
						if ( uncalibratedAndDeclined( contents ) )
							return null;
						return showAsDataset( contents, resolutionLevel );
					} );
		}
		catch ( NonExistingResolutionLevelException e )
		{
			showNonExistingResolutionLevelError( e );
			return null;
		}
	}

	/**
	 * Reads the dataset and wraps it into a {@link PyramidalDataset} <em>without</em>
	 * displaying it: no ImageJ window is opened and the {@link PyramidalService}
	 * active pyramidal is left alone, so the caller decides what to do with the
	 * result. This is the entry point for scripts and for commands that declare a
	 * {@code Dataset} output.
	 * <p>
	 * The resolution level is the one the preferred width selects.
	 * <p>
	 * Unlike {@link #readContents()}, which caches, this builds a fresh
	 * {@link PyramidalDataset} on every call — around the same cached contents, so
	 * only the first call reads the store.
	 *
	 * @return the dataset, or {@code null} if reading failed with an exception whose message is forwarded to {@link #errorHandler()}
	 */
	public PyramidalDataset readPyramidalDataset()
	{
		return openPyramidImage(
				() -> {
					final PyramidContents< ? > contents = readContents();
					final int suggestedLevel = contents.suggestResolutionLevel( preferredMaxWidth );
					if ( suggestedLevel != PyramidContents.NO_MATCHING_LEVEL )
						return new PyramidalDataset( context, contents, suggestedLevel );
					final int smallestLevel = contents.smallestResolutionLevel();
					logger.warn( "No resolution level of {} is as narrow as the preferred maximum of {}; returning the "
							+ "coarsest level {} instead.", inputUri, preferredMaxWidth, smallestLevel );
					return new PyramidalDataset( context, contents, smallestLevel );
				} );
	}

	/**
	 * Shows {@code resolutionLevel} of {@code contents} as a new ImageJ dataset,
	 * and makes it the active pyramidal of the {@link PyramidalService}.
	 * <p>
	 * Each label image of {@code contents} opens first, in a window of its own, at
	 * its level matching the width of {@code resolutionLevel}, so that the image
	 * window ends up in front. Its name is prefixed with the image's, e.g.
	 * {@code raw/labels}, since the window does not show which image it belongs to.
	 */
	private PyramidalDataset showAsDataset( final PyramidContents< ? > contents, final int resolutionLevel )
	{
		final int width = ( int ) contents.sizeAlongAxis( AxisCalibration.X, resolutionLevel );
		for ( final PyramidContents< ? > labels : readLabelImages( contents ) )
		{
			final String title = contents.name() + "/" + labels.name();
			final PyramidalDataset labelDataset = new PyramidalDataset( context, labels.withName( title ), matchingLabelLevel( labels, width ) );
			FirstPlanePrefetcher.run( labelDataset );
			context.getService( UIService.class ).show( labelDataset );
		}
		final PyramidalDataset dataset = new PyramidalDataset( context, contents, resolutionLevel );
		FirstPlanePrefetcher.run( dataset );
		context.getService( UIService.class ).show( dataset );
		context.getService( ActiveViewerService.class ).setActiveViewer( null );
		context.getService( PyramidalService.class ).setActivePyramidal( dataset );
		logger.info( "Opened dataset at resolution level {} in ImageJ: {}", resolutionLevel, inputUri );
		return dataset;
	}

	/**
	 * The finest level of {@code labels} no wider than {@code width}, else the coarsest.
	 * Matched by width rather than index, since a label pyramid may have fewer levels
	 * or start at a coarser resolution than its image.
	 */
	private static int matchingLabelLevel( final PyramidContents< ? > labels, final int width )
	{
		final int level = labels.suggestResolutionLevel( width );
		return level == PyramidContents.NO_MATCHING_LEVEL ? labels.smallestResolutionLevel() : level;
	}

	/**
	 * The confirmation text for the coarsest level, which is {@code width} pixels
	 * wide and thus wider than the preferred width. For a pyramid of several levels
	 * the message spells out that none of them is narrow enough.
	 */
	private String oversizeMessage( final PyramidContents< ? > contents, final long width )
	{
		final int numLevels = contents.numResolutionLevels();
		final StringBuilder message = new StringBuilder( "This image is wider than your preferred maximum width.\n\r\n" )
				.append( "Location: " ).append( inputUri ).append( "\n" )
				.append( "Width: " ).append( width )
				.append( " pixels (preferred maximum: " ).append( preferredMaxWidth ).append( " pixels)\n\r\n" );
		if ( numLevels > 1 )
			message.append( "The dataset has " ).append( numLevels )
					.append( " resolution levels, but even the smallest one is " )
					.append( width ).append( " pixels wide.\n\r\n" );
		return message.append( "Open it anyway?\n\r\n" )
				.append( "Large images can be slow to display and may exceed available memory.\n" )
				.append( "You can change the settings under:\n" )
				.append( "Plugins > OME-Zarr > Settings > Opening Behavior Settings." )
				.toString();
	}

	/**
	 * Default oversize confirmation: a modal ImageJ dialog whose "Cancel" button is
	 * a synonym for "Don't open", so only "Open anyway" opens the image. Requires a
	 * display and therefore cannot be used headlessly.
	 */
	private static boolean confirmWithDialog( final String message )
	{
		return new YesNoCancelDialog( IJ.getInstance(), CONFIRM_DIALOG_TITLE, message,
				"Open anyway", "Don't open" ).yesPressed();
	}

	/**
	 * Opens the {@link ome.zarr.fiji.Pyramidal} in BigDataViewer as a {@link PyramidalBdv} and registers
	 * it with the {@link PyramidalService} lifecycle.
	 * <p>
	 * BigDataViewer shows the whole pyramid and loads from the level that suits the
	 * current zoom, so the preferred width — a limit on the single level an ImageJ
	 * window would hold — does not apply and is not checked here.
	 *
	 * @return the resulting {@link BdvHandle}, or {@code null} if opening failed or
	 *   the user declined to open the image
	 */
	public BdvHandle showInBdv()
	{
		return showInBdv( null );
	}

	/**
	 * Adds the {@link ome.zarr.fiji.Pyramidal} as a {@link PyramidalBdv} to the already open
	 * BigDataViewer window of {@code bdvHandle}, and registers it with the {@link PyramidalService} lifecycle.
	 * Unlike {@link #showInBdv()}, it does not change the viewer's timepoint.
	 *
	 * @param bdvHandle the BigDataViewer to add to, or {@code null} to open a new window like {@link #showInBdv()}
	 * @return the resulting {@link BdvHandle}, or {@code null} if opening failed or
	 *   the user declined to open the image.
	 */
	public BdvHandle showInBdv( final BdvHandle bdvHandle )
	{
		return openPyramidImage(
				() -> {
					PyramidContents< ? > pyramidContents = readContents();
					if ( uncalibratedAndDeclined( pyramidContents ) )
						return null;
					final PyramidalBdv< ? > pyramidal = new PyramidalBdv<>( context, pyramidContents, sharedQueue );
					final BdvHandle result = BdvUtils.show( pyramidal, bdvHandle );
					addLabelImagesToBdv( pyramidal, result );
					context.getService( ActiveViewerService.class ).setActiveViewer( result.getViewerPanel() );
					logger.info( "{} pyramidal in BigDataViewer: {}", bdvHandle == null ? "Opened" : "Added", inputUri );
					return result;
				} );
	}

	/**
	 * Adds the label images of {@code image} to {@code bdvHandle}, one inactive source
	 * each, loaded through the image's queue.
	 * <p>
	 * {@link #showInBdv} calls this itself. It still exists for viewers that show the image in a
	 * BigDataViewer of their own.
	 *
	 * @param image the image read from this {@code OmeZarr}, shown in {@code bdvHandle}
	 * @param bdvHandle the BigDataViewer showing {@code image}
	 */
	public void addLabelImagesToBdv( final PyramidalBdv< ? > image, final BdvHandle bdvHandle )
	{
		for ( final PyramidContents< ? > labelContents : readLabelImages( image.getPyramidContents() ) )
		{
			final PyramidalBdv< ? > labels = image.onSameQueue( labelContents );
			BdvUtils.show( labels, bdvHandle );
			for ( final SourceAndConverter< ? > source : labels.asSources() )
				bdvHandle.getViewerPanel().state().setSourceActive( source, false );
		}
	}

	/**
	 * The label images of {@code image} that could be read, named as in its
	 * {@code labels} list. A label image that cannot be read is logged and left out,
	 * since it must not keep the image from being shown.
	 */
	private List< PyramidContents< ? > > readLabelImages( final PyramidContents< ? > image )
	{
		final List< PyramidContents< ? > > labelImages = new ArrayList<>();
		for ( final String name : image.labelImageNames() )
		{
			final URI labelUri = labelImageUri( name );
			try
			{
				labelImages.add( backend.read( labelUri, readOptions ).withName( name ) );
				logger.info( "Read label image: {}", labelUri );
			}
			catch ( RuntimeException e )
			{
				logger.warn( "Could not read the label image {}: {}", labelUri, e.getMessage() );
			}
		}
		return labelImages;
	}

	private URI labelImageUri( final String name )
	{
		try
		{
			// encodes characters a URI path cannot hold, e.g. spaces
			final String encodedName = new URI( null, null, name, null ).getRawPath();
			return URI.create( ZarrUtils.stripTrailingSlash( inputUri ) + "/labels/" + encodedName );
		}
		catch ( URISyntaxException e )
		{
			throw new IllegalArgumentException( "Not a valid label image name: " + name, e );
		}
	}

	/**
	 * Runs {@code imageOpener} and turns every expected reading failure into a
	 * user-facing message plus a log entry, returning {@code null} in that case.
	 */
	private < T > T openPyramidImage( final Supplier< T > imageOpener )
	{
		try
		{
			return imageOpener.get();
		}
		catch ( MultiImageDatasetException e )
		{
			showMultiImageNotSupported( e );
		}
		catch ( SingleArrayAxesUnknownException e )
		{
			showSingleArrayAxesUnknown( e );
		}
		catch ( UnsupportedOmeVersionException e )
		{
			return readAnywayOrReport( e, imageOpener );
		}
		catch ( NotAMultiscaleImageException e )
		{
			showNotAMultiscaleError( e );
		}
		catch ( S3SupportUnavailableException e )
		{
			showS3SupportUnavailable( e );
		}
		catch ( AwsProfileNotFoundException e )
		{
			showAwsProfileNotFound( e );
		}
		catch ( ReaderLibraryUnavailableException e )
		{
			showReaderLibraryUnavailable( e );
		}
		catch ( ZipArchiveUnsupportedException e )
		{
			showZipArchiveUnsupported( e );
		}
		catch ( StoreAccessException e )
		{
			showStoreAccessError( e );
		}
		catch ( IllegalArgumentException | JsonSyntaxException e )
		{
			showNonZarrError( e );
		}
		catch ( RuntimeException e )
		{
			showUnexpectedError( e );
		}
		return null;
	}

	private void showMultiImageNotSupported( final MultiImageDatasetException e )
	{
		errorHandler.accept( e.getMessage() );
		logger.info( e.getMessage() );
	}

	private void showSingleArrayAxesUnknown( final SingleArrayAxesUnknownException e )
	{
		errorHandler.accept( "Could not determine the axes of the single OME-Zarr array at: " + inputUri + "\n\r\n"
				+ "The array declares no axis names of its own and no parent multiscales metadata listing it could be read."
				+ "\n\r\nConsider opening one level higher in the hierarchy instead." );
		logger.info( "Cannot determine axes of single resolution level at {}: {}", inputUri, e.getMessage() );
	}

	/**
	 * Runs {@code imageOpener} again, accepting any OME-Zarr version, if
	 * {@link #withReadAnywayOffered offered} and the user agrees, and reports the
	 * unsupported version otherwise.
	 *
	 * @return what {@code imageOpener} returned, or {@code null} if it did not run again
	 */
	private < T > T readAnywayOrReport( final UnsupportedOmeVersionException e, final Supplier< T > imageOpener )
	{
		if ( !readAnywayOffered )
		{
			showUnsupportedOmeVersion( e );
			return null;
		}
		final boolean readAnyway = readAnywayConfirmed( e );
		if ( !readAnyway )
			return null;
		readOptions = readOptions.withAnyOmeVersionAccepted();
		return openPyramidImage( imageOpener );
	}

	private boolean readAnywayConfirmed( final UnsupportedOmeVersionException e )
	{
		final boolean readAnyway = openAnywayConfirmation.test( buildUnsupportedOmeVersionMessage( e )
				+ "Do you want to try reading the dataset anyway? It may be read wrongly." );
		logger.info( "{} declares OME-Zarr version {}, which the {} backend does not support. Reading it anyway: {}.",
				inputUri, e.getVersion(), e.getBackendName(), readAnyway );
		return readAnyway;
	}

	private String buildUnsupportedOmeVersionMessage( final UnsupportedOmeVersionException e )
	{
		final String suggested = backendSuggestion == null ? null : backendSuggestion.apply( e.getVersion() );
		return "This dataset is OME-Zarr " + e.getVersion() + ".\n\r\n"
				+ "Location: " + inputUri + "\n\r\n"
				+ "The " + e.getBackendName() + " reader backend only supports "
				+ String.join( ", ", e.getSupportedVersions() ) + ".\n\r\n"
				+ ( suggested == null ? "" : "The " + suggested + " reader backend supports it. Switch to it under "
						+ "Plugins > OME-Zarr > Settings > Opening Behavior Settings.\n\r\n" );
	}

	private void showUnsupportedOmeVersion( final UnsupportedOmeVersionException e )
	{
		errorHandler.accept( buildUnsupportedOmeVersionMessage( e ) + "It was not opened." );
		logger.info( "Cannot open {} with the {} backend: OME-Zarr version {} is unsupported",
				inputUri, e.getBackendName(), e.getVersion() );
	}

	private void showNotAMultiscaleError( final NotAMultiscaleImageException e )
	{
		errorHandler.accept( "Could not open dataset as image: " + inputUri + "\n\n"
				+ "The location is not a readable OME-Zarr multiscale image and could not be opened as a single resolution level."
				+ detailsParagraph( e ) );
		logger.warn( "Not a multiscale image: {}. Error message: {}", inputUri, e.getMessage() );
	}

	private void showS3SupportUnavailable( final S3SupportUnavailableException e )
	{
		errorHandler.accept( CANNOT_OPEN_MESSAGE_PREFIX + inputUri + "\n\r\n"
				+ "Reading from s3:// stores needs the AWS SDK, which is not installed here. "
				+ "It currently ships with Fiji-Latest only.\n\r\n"
				+ "Please use Fiji-latest instead. Download at https://fiji.sc" );
		final String cause = String.valueOf( e.getCause() );
		logger.warn( "Cannot open {}: the AWS SDK is not on the classpath ({})", inputUri, cause );
	}

	private void showAwsProfileNotFound( final AwsProfileNotFoundException e )
	{
		errorHandler.accept( CANNOT_OPEN_MESSAGE_PREFIX + inputUri + "\n\r\n"
				+ "The selected AWS profile '" + e.getProfile() + "' is not defined in ~/.aws/config or ~/.aws/credentials "
				+ "(anymore).\n\r\n"
				+ "Please define it there again, or choose another profile in "
				+ "Plugins > OME-Zarr > Settings > S3 Settings." );
		logger.warn( "Cannot open {}: AWS profile '{}' is not defined", inputUri, e.getProfile() );
	}

	private void showReaderLibraryUnavailable( final ReaderLibraryUnavailableException e )
	{
		errorHandler.accept( CANNOT_OPEN_MESSAGE_PREFIX + inputUri + "\n\r\n"
				+ "The selected backend (" + backend.getName() + ") needs a class that its library "
				+ "does not provide here:\n"
				+ e.getMissingClass() + "\n\r\n"
				+ "Please try one of these:\n"
				+ "- Switch the reader backend to zarr-java under "
				+ "Plugins > OME-Zarr > Settings > Opening Behavior Settings. "
				+ "If zarr-java is not offered there, enable the OME-Zarr update site under "
				+ "Help > Update... > Manage Update Sites.\n"
				+ "- Use Fiji-latest instead. Download at https://fiji.sc" );
		logger.warn( "Cannot open {} with the {} backend: reader library class missing ({})",
				inputUri, backend.getName(), e.getMissingClass() );
	}

	private void showZipArchiveUnsupported( final ZipArchiveUnsupportedException e )
	{
		errorHandler.accept( CANNOT_OPEN_MESSAGE_PREFIX + inputUri + "\n\r\n"
				+ "This is a zipped OME-Zarr archive (.ozx), which the " + e.getBackendName()
				+ " reader backend cannot read.\n\r\n"
				+ "Please switch the reader backend to zarr-java under "
				+ "Plugins > OME-Zarr > Settings > Opening Behavior Settings.\n\r\n"
				+ "If zarr-java is not offered there, enable the OME-Zarr update site under "
				+ "Help > Update... > Manage Update Sites." );
		logger.info( "Cannot open {} with the {} backend: zipped archives are unsupported", inputUri, e.getBackendName() );
	}

	private void showUnexpectedError( final RuntimeException e )
	{
		errorHandler.accept( CANNOT_OPEN_MESSAGE_PREFIX + inputUri + "\n\r\n"
				+ "An unexpected error occurred: " + details( e ) + "\n\r\n"
				+ "Please report this, together with the Fiji log, at "
				+ "https://github.com/BioImageTools/ome-zarr-fiji-java/issues" );
		logger.error( "Unexpected error while opening {}", inputUri, e );
	}

	/**
	 * A "Details:" paragraph with {@link #details}, or nothing when {@code e} has
	 * no cause, as its own message is then what the dialog already says.
	 */
	private static String detailsParagraph( final Throwable e )
	{
		return e.getCause() == null ? "" : "\n\nDetails: " + details( e );
	}

	/**
	 * The first line of the innermost cause's message, which usually names what
	 * actually went wrong (e.g. an HTTP status), or its class name if it has none.
	 */
	private static String details( final Throwable e )
	{
		Throwable root = e;
		// Bounded, as a cause chain can in principle form a cycle.
		for ( int depth = 0; depth < 32 && root.getCause() != null; depth++ )
			root = root.getCause();
		final String message = root.getMessage();
		if ( message == null || message.trim().isEmpty() )
			return root.getClass().getSimpleName();
		return message.trim().split( "\\R", 2 )[ 0 ];
	}

	private void showStoreAccessError( final Exception e )
	{
		// The wrapper's own message only repeats the location; the cause says what failed.
		errorHandler.accept( "Could not access the dataset at: " + inputUri
				+ ( e.getCause() == null ? "\n\n" + e.getMessage() : detailsParagraph( e ) ) );
		logger.warn( "Store access failed for {}: {}", inputUri, e.getMessage() );
	}

	private void showNonZarrError( final Exception e )
	{
		errorHandler.accept( "Could not open dataset as image: " + inputUri + "\n\n"
				+ "The opener for OME-Zarr only supports locations that contains OME-Zarr metadata, i.e. .zattrs, .zgroup, or zarr.json files."
				+ detailsParagraph( e ) );
		logger.warn( "Could not open dataset image: {}. Error message: {}", inputUri, e.getMessage() );
	}

	private void showNonExistingResolutionLevelError( final NonExistingResolutionLevelException e )
	{
		errorHandler.accept( "Could not open resolution level from dataset: " + inputUri + "\n\n" + e.getMessage() );
		logger.warn( "Could not open resolution level: {}. Error message: {}", inputUri, e.getMessage() );
	}
}
