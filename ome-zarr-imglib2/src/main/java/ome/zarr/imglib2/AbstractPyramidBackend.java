/*-
 * #%L
 * OME-Zarr reader based on imglib2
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
package ome.zarr.imglib2;

import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

import net.imglib2.type.NativeType;
import net.imglib2.type.numeric.RealType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ome.zarr.imglib2.exceptions.NotAMultiscaleImageException;
import ome.zarr.imglib2.exceptions.ReaderLibraryUnavailableException;
import ome.zarr.imglib2.exceptions.SingleArrayAxesUnknownException;
import ome.zarr.imglib2.exceptions.UnsupportedOmeVersionException;
import ome.zarr.imglib2.s3.exceptions.AwsProfileNotFoundException;
import ome.zarr.imglib2.s3.AwsProfiles;
import ome.zarr.imglib2.s3.S3Endpoints;
import ome.zarr.imglib2.util.ZarrUtils;

/**
 * Base class for {@link PyramidBackend} implementations that owns the
 * backend-agnostic part of {@link #read}: which kind of OME-Zarr node to try, in
 * what order, and what to do when none of them fits. Subclasses supply only the
 * reader-specific steps, so all backends resolve a given location the same way
 * and report the same failure for it.
 * <p>
 * {@link #read} and {@link #readSingleArray} are {@code final} because that
 * order is the contract {@link PyramidBackend#read} documents to callers, not a
 * per-backend choice. Everything that does vary per backend sits behind a
 * {@code protected} abstract method:
 * <ul>
 *   <li>{@link #readMultiscale} – read the node as a multiscales group;</li>
 *   <li>{@link #tryReadLevelFromParent} – read it as one level of its parent
 *       multiscales group;</li>
 *   <li>{@link #tryReadArrayNodeOnly} – read it from its own metadata alone.</li>
 * </ul>
 * {@link #readMultiscale} also lists the label images of the group, through
 * {@link #addLabelImageNames}, while it still has the group open.
 * The two {@code try*} hooks return {@code null} to mean "not applicable, try
 * the next thing" rather than throwing, so that declining is cheap and cannot be
 * confused with a genuine read failure.
 */
public abstract class AbstractPyramidBackend implements PyramidBackend
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	/** Message of the {@link IllegalArgumentException} thrown for a {@code null} URI. */
	protected static final String NO_LOCATION_MESSAGE = "No OME-Zarr location given";

	private final String awsProfile;

	/** A backend that reads S3 with the AWS SDK default profile. */
	protected AbstractPyramidBackend()
	{
		this( null );
	}

	/**
	 * @param awsProfile the AWS profile to read S3 with, a name from {@link AwsProfiles#names()}
	 *   or {@code null} for the AWS SDK default ({@code AWS_PROFILE}, else {@code default}).
	 *   Used for {@code s3:} URIs and for {@code http(s):} URLs of buckets that
	 *   {@linkplain S3Endpoints#isPrivateBucket refuse anonymous access}.
	 */
	protected AbstractPyramidBackend( final String awsProfile )
	{
		this.awsProfile = awsProfile;
	}

	/**
	 * @return the AWS profile for S3 reads, or {@code null} for the AWS SDK default
	 */
	protected String getAwsProfile()
	{
		return awsProfile;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Reads with {@link ReadOptions#ReadOptions() default options}, see {@link #read(URI, ReadOptions)}.
	 */
	@Override
	public final < T extends NativeType< T > & RealType< T > > PyramidContents< T > read( final URI inputUri )
	{
		return read( inputUri, new ReadOptions() );
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Reads {@code inputUri} as a multiscales group via
	 * {@link #readMultiscale}, falling back to {@link #readSingleArray} when that
	 * reports the node carries no multiscales metadata.
	 */
	@Override
	public final < T extends NativeType< T > & RealType< T > > PyramidContents< T > read( final URI inputUri,
			final ReadOptions options )
	{
		if ( options == null )
			throw new IllegalArgumentException( "No read options given" );
		if ( inputUri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		// Checked here so that it does not need to be repeated for all backends.
		if ( needsMissingAwsProfile( inputUri ) )
			throw new AwsProfileNotFoundException( inputUri.toString(), awsProfile );
		try
		{
			return readMultiscaleOrSingleArray( inputUri, options );
		}
		catch ( NoClassDefFoundError e )
		{
			throw new ReaderLibraryUnavailableException( inputUri.toString(), e );
		}
	}

	/**
	 * Whether {@code uri} would be read with the AWS profile, but the profile is no longer defined.
	 * The profile is looked up first, so that only a missing one can cost a probe of {@code uri}.
	 */
	private boolean needsMissingAwsProfile( final URI uri )
	{
		if ( awsProfile == null || AwsProfiles.names().contains( awsProfile ) )
			return false;
		return ZarrUtils.isS3( uri ) || S3Endpoints.isPrivateBucket( uri );
	}

	private < T extends NativeType< T > & RealType< T > > PyramidContents< T > readMultiscaleOrSingleArray(
			final URI inputUri, final ReadOptions options )
	{
		try
		{
			return readMultiscale( inputUri, options );
		}
		catch ( NotAMultiscaleImageException e )
		{
			// The location is a bare array (a single resolution level), not a
			// multiscales group. Read it as a one-level pyramid instead.
			return readSingleArray( inputUri, options );
		}
	}

	/**
	 * Adds the label images of the multiscales group at {@code imageUri} to its
	 * {@code contents}, as named by the {@code labels} key of its {@code labels/}
	 * group. For {@link #readMultiscale} to call while it still has the group open,
	 * so the lookup needs no second open.
	 * <p>
	 * Skips the lookup for a label image (no labels of its own) and for an
	 * archive (its label images cannot be addressed yet). A failing lookup is
	 * logged and yields no names, since labels must not keep the image from
	 * opening.
	 *
	 * @param imageUri location of the multiscales group
	 * @param contents the group as read so far
	 * @param lookup lists the names, or returns an empty list if there is no {@code labels/} group
	 * @return {@code contents} with the names of its label images
	 */
	protected final < T extends NativeType< T > & RealType< T > > PyramidContents< T > addLabelImageNames(
			final URI imageUri, final PyramidContents< T > contents, final Callable< List< String > > lookup )
	{
		if ( contents.labelMetadata() != null || ZarrUtils.isOzxArchive( imageUri ) )
			return contents;
		try
		{
			return contents.withLabelImageNames( lookup.call() );
		}
		catch ( Exception e )
		{
			logger.warn( "Could not list the label images of {}: {}", imageUri, e.getMessage() );
			return contents;
		}
	}

	/**
	 * Refuses a dataset whose declared OME-Zarr version this backend does not
	 * read. The read then fails, and
	 * an interactive caller such as Fiji can offer to read it
	 * {@link ReadOptions#withAnyOmeVersionAccepted() anyway}.
	 * <p>
	 * Passes when the read accepts any version, when the metadata declares no
	 * version, and when {@link #supportedOmeVersions()} is empty, i.e. the
	 * backend declares none.
	 *
	 * @param version the declared OME-Zarr version, or {@code null}
	 * @param uri location of the dataset, for the message
	 * @param options the options of the read
	 * @throws UnsupportedOmeVersionException if {@code version} is not among {@link #supportedOmeVersions()}
	 */
	protected final void ensureOmeVersionSupported( final String version, final URI uri, final ReadOptions options )
	{
		// nothing to check
		if ( options.acceptsAnyOmeVersion() || version == null )
			return;
		// nothing to refuse
		final Set< String > supported = supportedOmeVersions();
		if ( supported.isEmpty() || supported.contains( version ) )
			return;
		throw new UnsupportedOmeVersionException( uri.toString(), version, getName(), supported );
	}

	/**
	 * Reads the multiscales group at {@code inputUri} as a pyramid with one level
	 * per resolution described by its multiscales metadata, with its label images
	 * added by {@link #addLabelImageNames}.
	 *
	 * @param <T> pixel type
	 * @param inputUri location of the OME-Zarr node to read
	 * @param options how to read it
	 * @return the group as a pyramid of one or more resolution levels
	 * @throws NotAMultiscaleImageException if the node carries no multiscales
	 *   metadata — this is what makes {@link #read} fall back to
	 *   {@link #readSingleArray}, so it must be thrown rather than reported some
	 *   other way
	 */
	protected abstract < T extends NativeType< T > & RealType< T > > PyramidContents< T > readMultiscale( final URI inputUri,
			final ReadOptions options );

	/**
	 * Reads the array at {@code arrayUri} as a one-level pyramid, trying in order:
	 * <ol>
	 *   <li>{@link #tryReadLevelFromParent} against the immediate parent (see
	 *       {@link ZarrUtils#parentUri}), when a parent exists — this is the route
	 *       that recovers axes, scale and OMERO from the parent multiscales group,
	 *       and the only one that can interpret an OME-Zarr v0.4 / Zarr v2 level;</li>
	 *   <li>{@link #tryReadArrayNodeOnly} against the array itself — typically the
	 *       Zarr v3 {@code dimension_names}, read uncalibrated.</li>
	 * </ol>
	 * Taking the second route means the scale and unit are placeholders rather than
	 * anything the dataset states (see
	 * {@link ome.zarr.imglib2.metadata.AxisCalibration#createPlaceholderCalibration}).
	 * <p>
	 * If both decline (return {@code null}), the array cannot be interpreted and a
	 * {@link SingleArrayAxesUnknownException} is thrown.
	 *
	 * @param <T> pixel type
	 * @param arrayUri location of the array node (a single resolution level)
	 * @param options how to read it
	 * @return the level as a one-level {@link PyramidContents}
	 * @throws SingleArrayAxesUnknownException if neither hook can read the array
	 * @throws NotAMultiscaleImageException if there is no readable array at
	 *   {@code arrayUri} at all
	 */
	protected final < T extends NativeType< T > & RealType< T > > PyramidContents< T > readSingleArray( final URI arrayUri,
			final ReadOptions options )
	{
		if ( arrayUri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		final URI parentUri = ZarrUtils.parentUri( arrayUri );
		if ( parentUri != null )
		{
			final PyramidContents< T > viaParent = tryReadLevelFromParent( parentUri, arrayUri, options );
			if ( viaParent != null )
				return viaParent;
		}
		final PyramidContents< T > nodeOnly = tryReadArrayNodeOnly( arrayUri, options );
		if ( nodeOnly != null )
		{
			logger.warn( "Opening {} with a placeholder calibration: its axis names are correct, but "
					+ "neither scale nor unit were supplied. "
					+ "Measurements taken from this image are in pixels, not in physical units.", arrayUri );
			return nodeOnly;
		}
		throw new SingleArrayAxesUnknownException( arrayUri.toString() );
	}

	/**
	 * Attempts to read {@code arrayUri} as one level of the multiscales group at
	 * {@code parentUri}, returning a one-level pyramid carrying that level's axes,
	 * scale and transform plus the group's OMERO metadata.
	 *
	 * @param <T> pixel type
	 * @param parentUri location of the presumed parent multiscales group
	 * @param arrayUri location of the array node being read
	 * @param options how to read it
	 * @return the level as a one-level pyramid, or {@code null} when the parent is
	 *   not a readable multiscales group or does not list this array
	 * @throws UnsupportedOmeVersionException if the parent declares an OME-Zarr
	 *   version this backend cannot read
	 */
	protected abstract < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadLevelFromParent(
			final URI parentUri, final URI arrayUri, final ReadOptions options );

	/**
	 * Attempts to read {@code arrayUri} purely from its own metadata, without a
	 * parent multiscales group: typically from the Zarr v3
	 * {@code dimension_names}, read uncalibrated (unit scale, no units, no
	 * OMERO).
	 *
	 * @param <T> pixel type
	 * @param arrayUri location of the array node being read
	 * @param options how to read it
	 * @return the array as a one-level pyramid, or {@code null} when it declares
	 *   no usable axis names of its own (e.g. a Zarr v2 array)
	 * @throws NotAMultiscaleImageException if there is no readable array at
	 *   {@code arrayUri} at all (e.g., a group, a wrong/missing location)
	 */
	protected abstract < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadArrayNodeOnly( final URI arrayUri,
			final ReadOptions options );
}
