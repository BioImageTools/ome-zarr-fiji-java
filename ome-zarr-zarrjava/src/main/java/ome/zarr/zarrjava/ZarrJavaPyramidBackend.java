/*-
 * #%L
 * OME-Zarr reader based on zarr-java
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
package ome.zarr.zarrjava;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.zarr.zarrjava.ZarrException;
import dev.zarr.zarrjava.core.Array;
import dev.zarr.zarrjava.core.Attributes;
import dev.zarr.zarrjava.core.Group;
import dev.zarr.zarrjava.core.Node;
import dev.zarr.conventions.ome.MultiscaleImage;
import dev.zarr.conventions.ome.metadata.Axis;
import dev.zarr.conventions.ome.metadata.Dataset;
import dev.zarr.conventions.ome.metadata.ImageLabel;
import dev.zarr.conventions.ome.metadata.MultiscalesEntry;
import dev.zarr.conventions.ome.metadata.OmeroChannel;
import dev.zarr.conventions.ome.metadata.OmeroMetadata;
import dev.zarr.conventions.ome.metadata.OmeroRdefs;
import dev.zarr.conventions.ome.metadata.OmeroWindow;
import dev.zarr.conventions.ome.metadata.transform.CoordinateTransformation;
import dev.zarr.conventions.ome.metadata.transform.ScaleCoordinateTransformation;
import dev.zarr.conventions.ome.metadata.transform.TranslationCoordinateTransformation;
import dev.zarr.conventions.ome.v0_6.Scene;
import dev.zarr.conventions.ome.v0_6.metadata.SceneMetadata;
import dev.zarr.zarrjava.store.FilesystemStore;
import dev.zarr.zarrjava.store.HttpStore;
import dev.zarr.zarrjava.store.ReadOnlyZipStore;
import dev.zarr.zarrjava.store.Store;
import dev.zarr.zarrjava.store.StoreException;
import dev.zarr.zarrjava.store.StoreHandle;

import net.imglib2.cache.img.CachedCellImg;
import net.imglib2.cache.CacheLoader;
import net.imglib2.cache.LoaderCache;
import net.imglib2.cache.img.LoadedCellCacheLoader;
import net.imglib2.img.basictypeaccess.AccessFlags;
import net.imglib2.img.basictypeaccess.ArrayDataAccessFactory;
import net.imglib2.img.basictypeaccess.array.ArrayDataAccess;
import net.imglib2.img.cell.Cell;
import net.imglib2.img.cell.CellGrid;
import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.type.NativeType;
import net.imglib2.type.numeric.RealType;
import net.imglib2.type.numeric.integer.ByteType;
import net.imglib2.type.numeric.integer.IntType;
import net.imglib2.type.numeric.integer.LongType;
import net.imglib2.type.numeric.integer.ShortType;
import net.imglib2.type.numeric.integer.UnsignedByteType;
import net.imglib2.type.numeric.integer.UnsignedIntType;
import net.imglib2.type.numeric.integer.UnsignedLongType;
import net.imglib2.type.numeric.integer.UnsignedShortType;
import net.imglib2.type.numeric.real.DoubleType;
import net.imglib2.type.numeric.real.FloatType;
import net.imglib2.util.Cast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ome.zarr.imglib2.exceptions.MultiImageDatasetException;
import ome.zarr.imglib2.exceptions.NotAMultiscaleImageException;
import ome.zarr.imglib2.exceptions.PyramidLevelAccessException;
import ome.zarr.imglib2.exceptions.SceneDatasetException;
import ome.zarr.imglib2.s3.exceptions.S3SupportUnavailableException;
import ome.zarr.imglib2.exceptions.StoreAccessException;
import ome.zarr.imglib2.AbstractPyramidBackend;
import ome.zarr.imglib2.PyramidBackend;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.CellCacheConfig;
import ome.zarr.imglib2.ReadOptions;
import ome.zarr.imglib2.util.ZarrUtils;
import ome.zarr.imglib2.metadata.AxisCalibration;
import ome.zarr.imglib2.metadata.Omero;
import ome.zarr.imglib2.metadata.ImageLabel.Color;
import ome.zarr.imglib2.metadata.ImageLabel.Property;
import ome.zarr.imglib2.metadata.ImageLabel.Source;

/**
 * {@link PyramidBackend} that reads OME-Zarr images with the zarr-java library.
 * Supports OME-Zarr v0.4 (Zarr v2), v0.5 and v0.6 (Zarr v3).
 */
public class ZarrJavaPyramidBackend extends AbstractPyramidBackend
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	public ZarrJavaPyramidBackend()
	{
		super();
	}

	/**
	 * @param awsProfile the AWS profile for {@code s3:} URIs, or {@code null} for
	 *   the AWS SDK default; see {@link AbstractPyramidBackend#AbstractPyramidBackend(String)}
	 */
	public ZarrJavaPyramidBackend( final String awsProfile )
	{
		super( awsProfile );
	}

	/**
	 * Convenience entry point for reading an OME-Zarr image with the zarr-java
	 * backend without first constructing a backend instance. Equivalent to
	 * {@code new ZarrJavaPyramidBackend().read( inputUri )}.
	 *
	 * @param <T> pixel type of the image being read
	 * @param inputUri location of the OME-Zarr root; either a {@code file:} URI
	 *   for local datasets or an {@code http(s):} URI for remote datasets
	 * @return the image as an immutable {@link PyramidContents} of one or more
	 *   resolution levels
	 * @see PyramidBackend#read(URI)
	 */
	public static < T extends NativeType< T > & RealType< T > > PyramidContents< T > readPyramid( final URI inputUri )
	{
		return new ZarrJavaPyramidBackend().read( inputUri );
	}

	@Override
	public String getName()
	{
		return "zarr-java";
	}

	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > readMultiscale( final URI inputUri,
			final ReadOptions options )
	{
		final MultiscaleImage multiscaleImage = openMultiscaleImage( inputUri );
		return readMultiscale( multiscaleImage, inputUri, MultiscaleTransformV06.read( multiscaleImage, inputUri ), null,
				options );
	}

	/**
	 * @param intrinsicTo transform from the image's intrinsic coordinate system
	 *   into the one it is shown in, or {@code null} to show it in the intrinsic one
	 * @param name the image's name, or {@code null} for the one its metadata gives
	 */
	private static < T extends NativeType< T > & RealType< T > > PyramidContents< T > readMultiscale(
			final MultiscaleImage multiscaleImage, final URI inputUri, final AffineTransform3D intrinsicTo,
			final String name, final ReadOptions options )
	{
		final MultiscalesEntry entry = readMultiscalesEntry( multiscaleImage, inputUri );

		final int numResolutionLevels = countResolutionLevels( multiscaleImage );

		final Array level0Array = openLevel( multiscaleImage, 0, inputUri );
		final T type = typeForZarrDataType( level0Array.metadata().dataType().getMA2DataType() );

		// zarr shape is C-order [t, c, z, y, x]; imglib2 uses F-order [x, y, z, c, t]
		final long[] zarrShape = level0Array.metadata().shape;
		final long[] dimensions = reverseToLong( zarrShape );
		final int numDimensions = dimensions.length;

		final double[] level0Scales = getLevel0Scales( entry, numDimensions );

		final CachedCellImg< T, ? >[] cachedCellImgs = Cast.unchecked( new CachedCellImg[ numResolutionLevels ] );
		for ( int level = 0; level < numResolutionLevels; level++ )
		{
			cachedCellImgs[ level ] = createCellImg( openLevel( multiscaleImage, level, inputUri ), type, options );
		}

		final AxisCalibration[][] axesPerLevel = new AxisCalibration[ numResolutionLevels ][];
		for ( int level = 0; level < numResolutionLevels; level++ )
		{
			final double[] levelScales = findLevelScale( entry, level );
			final double[] axisScales = levelScales != null ? levelScales : level0Scales;
			axesPerLevel[ level ] = createAxisCalibrations( entry.axes, axisScales );
		}

		final AffineTransform3D[] transforms = createTransforms( entry, numResolutionLevels, level0Scales );
		preConcatenate( transforms, intrinsicTo );

		final Omero omero = convertOmero( multiscaleImage.getOmeroMetadata() );
		final ome.zarr.imglib2.metadata.ImageLabel labelMetadata = convertImageLabel( imageLabelOf( multiscaleImage ) );

		return PyramidContents.< T >builder()
				.name( name != null ? name : entry.name != null ? entry.name : defaultName( inputUri ) )
				.type( type )
				.transforms( transforms )
				.cachedCellImgs( cachedCellImgs )
				.axesPerLevel( axesPerLevel )
				.omero( omero )
				.labelMetadata( labelMetadata )
				.build();
	}

	@Override
	protected List< String > readLabelImageNames( final URI imageUri )
	{
		try
		{
			return openMultiscaleImage( imageUri ).getLabels();
		}
		catch ( IOException | ZarrException e )
		{
			throw new StoreAccessException( imageUri.toString(), e );
		}
	}

	/**
	 * zarr-java has {@code getImageLabel()} only on its OME-Zarr 0.5 and 0.6
	 * classes, not on the {@link MultiscaleImage} interface, so OME-Zarr 0.4
	 * label images are read without it.
	 */
	private static ImageLabel imageLabelOf( final MultiscaleImage image )
	{
		if ( image instanceof dev.zarr.conventions.ome.v0_5.MultiscaleImage )
			return ( ( dev.zarr.conventions.ome.v0_5.MultiscaleImage ) image ).getImageLabel();
		if ( image instanceof dev.zarr.conventions.ome.v0_6.MultiscaleImage )
			return ( ( dev.zarr.conventions.ome.v0_6.MultiscaleImage ) image ).getImageLabel();
		return null;
	}

	private static ome.zarr.imglib2.metadata.ImageLabel convertImageLabel( final ImageLabel source )
	{
		if ( source == null )
			return null;
		List< Color > colors = null;
		if ( source.colors != null )
		{
			colors = new ArrayList<>( source.colors.size() );
			for ( final ImageLabel.Color color : source.colors )
				colors.add( new Color( color.labelValue,
						color.rgba == null ? null : color.rgba.stream().mapToInt( Integer::intValue ).toArray() ) );
		}
		List< Property > properties = null;
		if ( source.properties != null )
		{
			properties = new ArrayList<>( source.properties.size() );
			for ( final ImageLabel.Property property : source.properties )
				properties.add( new Property( property.labelValue, property.getAdditionalProperties() ) );
		}
		final Source imageSource = source.source == null ? null : new Source( source.source.image );
		return new ome.zarr.imglib2.metadata.ImageLabel( colors, properties, imageSource, source.version );
	}

	private static Omero convertOmero( final OmeroMetadata source )
	{
		if ( source == null )
			return null;
		List< Omero.Channel > channels = null;
		if ( source.channels != null )
		{
			channels = new ArrayList<>( source.channels.size() );
			for ( final OmeroChannel channel : source.channels )
				channels.add( convertChannel( channel ) );
		}
		return new Omero( source.id != null ? source.id : 0, source.name, convertRdefs( source.rdefs ), channels );
	}

	private static Omero.Rdefs convertRdefs( final OmeroRdefs source )
	{
		if ( source == null )
			return null;
		return new Omero.Rdefs(
				source.defaultT != null ? source.defaultT : 0,
				source.defaultZ != null ? source.defaultZ : 0,
				source.model );
	}

	private static Omero.Channel convertChannel( final OmeroChannel source )
	{
		if ( source == null )
			return null;
		return new Omero.Channel(
				source.active != null && source.active,
				source.coefficient != null ? source.coefficient : 0.0,
				source.color,
				source.family,
				source.inverted != null && source.inverted,
				source.label,
				convertWindow( source.window ) );
	}

	private static Omero.Channel.Window convertWindow( final OmeroWindow source )
	{
		if ( source == null )
			return null;
		return new Omero.Channel.Window(
				source.start != null ? source.start : 0.0,
				source.end != null ? source.end : 0.0,
				source.min != null ? source.min : 0.0,
				source.max != null ? source.max : 0.0 );
	}

	// ---------------------------------------------------------------------
	// Store / path helpers
	// ---------------------------------------------------------------------

	private MultiscaleImage openMultiscaleImage( final URI uri )
	{
		// Ahead of the try: the catch clauses below dereference uri themselves.
		if ( uri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		try
		{
			return openMultiscaleImageFromHandle( resolveHandle( uri ), uri );
		}
		catch ( StoreException e )
		{
			// Store-level failures. Wrap them in a backend-agnostic exception.
			throw new StoreAccessException( uri.toString(), e );
		}
		catch ( S3SupportUnavailableException e )
		{
			throw e;
		}
		catch ( RuntimeException e )
		{
			if ( isS3( uri ) && S3StoreFactory.isSdkException( e ) )
				throw new StoreAccessException( uri.toString(), e );
			throw e;
		}
	}

	private StoreHandle resolveHandle( final URI uri )
	{
		if ( uri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		// A zipped archive is the dataset: its ZIP root is the OME-Zarr root.
		if ( ZarrUtils.isOzxArchive( uri ) )
			return new ReadOnlyZipStore( archiveHandle( uri ) ).resolve();
		return storeFor( uri ).resolve();
	}

	/**
	 * Handle for the {@code .ozx} file itself, which {@link ReadOnlyZipStore}
	 * reads as one stream.
	 * <p>
	 * The archive is a named entry of its parent store, not a store root:
	 * {@link HttpStore} appends a trailing slash to a root, and
	 * {@code GET /path/img.ozx/} is a 404.
	 */
	private StoreHandle archiveHandle( final URI uri )
	{
		final URI parent = ZarrUtils.parentUri( uri );
		final String name = ZarrUtils.lastSegment( uri );
		if ( parent == null || name.isEmpty() )
			throw new IllegalArgumentException( "Zipped OME-Zarr archive has no parent location: " + uri );
		return storeFor( ZarrUtils.stripTrailingSlash( parent ) ).resolve( name );
	}

	private Store storeFor( final URI uri )
	{
		final String scheme = uri.getScheme();
		if ( scheme == null || "file".equalsIgnoreCase( scheme ) )
			return new FilesystemStore( Paths.get( uri ) );
		if ( "http".equalsIgnoreCase( scheme ) || "https".equalsIgnoreCase( scheme ) )
			return new HttpStore( uri.toString() );
		if ( isS3( uri ) )
			return createS3Store( uri );
		throw new IllegalArgumentException( "Unsupported URI scheme '" + scheme + "' for OME-Zarr location: " + uri );
	}

	private Store createS3Store( final URI uri )
	{
		try
		{
			return S3StoreFactory.create( uri, getAwsProfile() );
		}
		catch ( NoClassDefFoundError e )
		{
			throw new S3SupportUnavailableException( uri.toString(), e );
		}
	}

	private static boolean isS3( final URI uri )
	{
		return "s3".equalsIgnoreCase( uri.getScheme() );
	}

	private static MultiscaleImage openMultiscaleImageFromHandle( final StoreHandle handle, final URI uri )
	{
		try
		{
			return MultiscaleImage.open( handle );
		}
		catch ( ZarrException | IOException e )
		{
			checkForMultiImageLayout( handle, uri );
			throw new NotAMultiscaleImageException( uri.toString(), e );
		}
	}

	/**
	 * Reads the zarr.json attributes and throws {@link MultiImageDatasetException}
	 * if the {@code bioformats2raw.layout} marker is present in the {@code ome}
	 * attribute, or {@link SceneDatasetException} if a {@code scene} is. Called
	 * after {@link MultiscaleImage#open} fails so we never make an extra network
	 * round-trip for datasets that open normally.
	 */
	private static void checkForMultiImageLayout( final StoreHandle handle, final URI uri )
	{
		try
		{
			final Attributes attrs = Group.open( handle ).metadata().attributes();
			final Object ome = attrs.get( "ome" );
			if ( !( ome instanceof Map ) )
				return;
			if ( ( ( Map< ?, ? > ) ome ).containsKey( "bioformats2raw.layout" ) )
				throw new MultiImageDatasetException( uri.toString() );
			if ( ( ( Map< ?, ? > ) ome ).containsKey( "scene" ) )
				throw new SceneDatasetException( uri.toString(), sceneImagePaths( ( ( Map< ?, ? > ) ome ).get( "scene" ) ) );
		}
		catch ( MultiImageDatasetException e )
		{
			throw e;
		}
		catch ( Exception e )
		{
			logger.debug( "Could not read group attributes from {}: {}", uri, e.getMessage() );
		}
	}

	/**
	 * The image paths in the raw {@code scene} attribute, read without parsing it
	 * as {@link SceneMetadata}, so that a scene this backend cannot place is still
	 * recognized as one.
	 */
	private static List< String > sceneImagePaths( final Object scene )
	{
		final Set< String > paths = new LinkedHashSet<>();
		final Object transformations = scene instanceof Map ? ( ( Map< ?, ? > ) scene ).get( "coordinateTransformations" ) : null;
		if ( transformations instanceof List )
			for ( final Object ct : ( List< ? > ) transformations )
				if ( ct instanceof Map )
					for ( final String end : new String[] { "input", "output" } )
					{
						final Object ref = ( ( Map< ?, ? > ) ct ).get( end );
						final Object path = ref instanceof Map ? ( ( Map< ?, ? > ) ref ).get( "path" ) : null;
						if ( path instanceof String && !( ( String ) path ).isEmpty() )
							paths.add( ( String ) path );
					}
		return new ArrayList<>( paths );
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * An image that cannot be read, or that the scene's transformations do not
	 * connect to the reference coordinate system, is logged and left out. Label
	 * images of the scene's images are not listed.
	 *
	 * @throws NotAMultiscaleImageException if no image of the scene could be placed
	 */
	@Override
	public List< PyramidContents< ? > > readScene( final URI sceneUri, final ReadOptions options )
	{
		if ( sceneUri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		final SceneMetadata scene = openSceneMetadata( sceneUri );
		final Map< String, dev.zarr.conventions.ome.v0_6.MultiscaleImage > images = new LinkedHashMap<>();
		final Map< String, dev.zarr.conventions.ome.v0_6.metadata.MultiscalesEntry > entries = new LinkedHashMap<>();
		for ( final String path : SceneTransforms.imagePaths( scene ) )
		{
			final URI imageUri = ZarrUtils.childUri( sceneUri, path );
			try
			{
				final MultiscaleImage image = openMultiscaleImage( imageUri );
				if ( !( image instanceof dev.zarr.conventions.ome.v0_6.MultiscaleImage ) )
				{
					logger.warn( "Leaving image '{}' out of the scene at {}: it is not an OME-Zarr 0.6 image", path, sceneUri );
					continue;
				}
				final dev.zarr.conventions.ome.v0_6.MultiscaleImage v06 = ( dev.zarr.conventions.ome.v0_6.MultiscaleImage ) image;
				entries.put( path, v06.getMultiscalesEntry( 0 ) );
				images.put( path, v06 );
			}
			catch ( ZarrException | RuntimeException e )
			{
				logger.warn( "Leaving image '{}' out of the scene at {}: {}", path, sceneUri, e.getMessage() );
			}
		}
		final Map< String, AffineTransform3D > toReference = SceneTransforms.toReference( scene, entries, sceneUri );
		final List< PyramidContents< ? > > contents = new ArrayList<>();
		for ( final Map.Entry< String, AffineTransform3D > image : toReference.entrySet() )
		{
			final String path = image.getKey();
			contents.add( readMultiscale( images.get( path ), ZarrUtils.childUri( sceneUri, path ), image.getValue(), path,
					options ) );
		}
		if ( contents.isEmpty() )
			throw new NotAMultiscaleImageException( "No image of the scene could be placed: " + sceneUri );
		return contents;
	}

	private SceneMetadata openSceneMetadata( final URI sceneUri )
	{
		try
		{
			return Scene.openScene( resolveHandle( sceneUri ) ).getSceneMetadata();
		}
		catch ( StoreException e )
		{
			throw new StoreAccessException( sceneUri.toString(), e );
		}
		catch ( IOException | ZarrException e )
		{
			throw new NotAMultiscaleImageException( sceneUri.toString(), e );
		}
	}

	/** Fallback dataset name when the multiscales entry has none. */
	private static String defaultName( final URI inputUri )
	{
		if ( "file".equalsIgnoreCase( inputUri.getScheme() ) )
			return Paths.get( inputUri ).getFileName().toString();
		final String path = inputUri.getPath();
		if ( path == null || path.isEmpty() )
			return "";
		final String trimmed = path.endsWith( "/" ) ? path.substring( 0, path.length() - 1 ) : path;
		final int slash = trimmed.lastIndexOf( '/' );
		return slash >= 0 ? trimmed.substring( slash + 1 ) : trimmed;
	}

	private static MultiscalesEntry readMultiscalesEntry( final MultiscaleImage multiscaleImage, final URI inputUri )
	{
		try
		{
			return multiscaleImage.getMultiscaleNode( 0 );
		}
		catch ( ZarrException | NullPointerException | IndexOutOfBoundsException e )
		{
			// NB: getMultiscaleNode declares only ZarrException, but in practice zarr-java
			// leaks a NullPointerException when there is no multiscales entry and an
			// IndexOutOfBoundsException when the entry array is empty. Surface both as a
			// missing-metadata error rather than letting them bubble up unhandled.
			final StoreHandle handle = multiscaleImage.getStoreHandle();
			if ( handle != null )
				checkForMultiImageLayout( handle, inputUri );
			throw new NotAMultiscaleImageException( "No multiscale metadata at: " + inputUri, e );
		}
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Reads the parent as a zarr-java {@link MultiscaleImage} and matches
	 * {@code arrayUri} against the {@code path} of its multiscales datasets.
	 */
	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadLevelFromParent(
			final URI parentUri, final URI arrayUri, final ReadOptions options )
	{
		final MultiscaleImage parent;
		final MultiscalesEntry entry;
		try
		{
			parent = openMultiscaleImage( parentUri );
			entry = parent.getMultiscaleNode( 0 );
		}
		catch ( ZarrException | RuntimeException e )
		{
			logger.debug( "Parent of {} is not a usable multiscales group: {}", arrayUri, e.getMessage() );
			return null;
		}
		final int levelIndex = levelIndexForChild( entry, arrayUri );
		if ( levelIndex < 0 )
		{
			logger.debug( "Parent multiscales at {} does not list child array {}", parentUri, arrayUri );
			return null;
		}
		return buildSingleLevelFromParent( parent, entry, levelIndex, arrayUri, options );
	}

	private static int levelIndexForChild( final MultiscalesEntry entry, final URI arrayUri )
	{
		if ( entry == null || entry.datasets == null )
			return -1;
		for ( int i = 0; i < entry.datasets.size(); i++ )
		{
			final Dataset dataset = entry.datasets.get( i );
			if ( dataset != null && ZarrUtils.isChildPath( arrayUri, dataset.path ) )
				return i;
		}
		return -1;
	}

	private static < T extends NativeType< T > & RealType< T > > PyramidContents< T > buildSingleLevelFromParent(
			final MultiscaleImage parent, final MultiscalesEntry entry, final int levelIndex, final URI arrayUri,
			final ReadOptions options )
	{
		final Array array = openLevel( parent, levelIndex, arrayUri );
		final T type = typeForZarrDataType( array.metadata().dataType().getMA2DataType() );
		final CachedCellImg< T, ? > img = createCellImg( array, type, options );

		final int numDimensions = img.numDimensions();
		final double[] level0Scales = getLevel0Scales( entry, numDimensions );
		final double[] levelScales = findLevelScale( entry, levelIndex );
		final double[] axisScales = levelScales != null ? levelScales : level0Scales;
		final AxisCalibration[] axes = createAxisCalibrations( entry.axes, axisScales );

		final AffineTransform3D[] transforms = createTransforms( entry, entry.datasets.size(), level0Scales );
		preConcatenate( transforms, MultiscaleTransformV06.read( parent, arrayUri ) );
		final AffineTransform3D transform = transforms[ levelIndex ];
		final Omero omero = convertOmero( parent.getOmeroMetadata() );
		final String name = entry.name != null ? entry.name : defaultName( arrayUri );

		return PyramidContents.singleLevel( name, type, transform, img, axes, omero );
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Takes the axis names from {@link dev.zarr.zarrjava.v3.ArrayMetadata#dimensionNames},
	 * which only a Zarr v3 array has; a Zarr v2 array therefore declines.
	 */
	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadArrayNodeOnly( final URI arrayUri,
			final ReadOptions options )
	{
		if ( arrayUri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		final Node node;
		try
		{
			node = Node.open( resolveHandle( arrayUri ) );
		}
		catch ( ZarrException | IOException | RuntimeException e )
		{
			throw new NotAMultiscaleImageException( arrayUri.toString(), e );
		}
		if ( !( node instanceof Array ) ) // a group, e.g. labels/
			throw new NotAMultiscaleImageException( arrayUri.toString() );
		final Array array = ( Array ) node;
		final String[] names = dimensionNames( array );
		if ( names.length == 0 )
			return null;
		final T type = typeForZarrDataType( array.metadata().dataType().getMA2DataType() );
		final CachedCellImg< T, ? > img = createCellImg( array, type, options );
		final AxisCalibration[] axes = AxisCalibration.createPlaceholderCalibration( names );
		return PyramidContents.singleLevelWithPlaceholderCalibration( ZarrUtils.lastSegment( arrayUri ), type, img, axes );
	}

	/**
	 * Zarr v3 {@code dimension_names} of {@code arr} reversed into imglib2 F-order
	 * (as {@link #reverseToLong} does for the shape), or an empty array for a Zarr
	 * v2 array (which has none).
	 */
	private static String[] dimensionNames( final Array arr )
	{
		final dev.zarr.zarrjava.core.ArrayMetadata metadata = arr.metadata();
		if ( metadata instanceof dev.zarr.zarrjava.v3.ArrayMetadata )
		{
			final String[] names = ( ( dev.zarr.zarrjava.v3.ArrayMetadata ) metadata ).dimensionNames;
			if ( names != null )
				return reverse( names );
		}
		return new String[ 0 ];
	}

	/**
	 * Builds the cell image the way {@code ReadOnlyCachedCellImgFactory} does, but
	 * with the {@link CellCacheConfig} of {@code options}, since the factory offers only
	 * two of them.
	 */
	private static < T extends NativeType< T > & RealType< T >, A extends ArrayDataAccess< A > > CachedCellImg< T, A > createCellImg(
			final Array arr, final T type, final ReadOptions options )
	{
		final CellGrid grid = new CellGrid( reverseToLong( arr.metadata().shape ), reverseToInt( arr.metadata().chunkShape() ) );
		final Set< AccessFlags > flags = AccessFlags.setOf( AccessFlags.VOLATILE );
		final A access = ArrayDataAccessFactory.get( type, flags );
		final CacheLoader< Long, Cell< A > > loader = LoadedCellCacheLoader.get( grid, new ZarrJavaCellLoader<>( arr ), type, flags );
		final LoaderCache< Long, Cell< A > > cache = options.getCellCacheConfig().createLoaderCache();
		return new CachedCellImg<>( grid, type, cache.withLoader( loader ), access );
	}

	// ---------------------------------------------------------------------
	// Resolution level helpers
	// ---------------------------------------------------------------------

	private static int countResolutionLevels( final MultiscaleImage multiscaleImage )
	{
		try
		{
			return multiscaleImage.getScaleLevelCount();
		}
		catch ( ZarrException e )
		{
			return 1;
		}
	}

	private static Array openLevel( final MultiscaleImage multiscaleImage, final int levelIndex, final URI inputUri )
	{
		try
		{
			return multiscaleImage.openScaleLevel( levelIndex );
		}
		catch ( IOException | ZarrException e )
		{
			throw new PyramidLevelAccessException( inputUri.toString(), levelIndex, e );
		}
	}

	// ---------------------------------------------------------------------
	// Axis / scale helpers
	// ---------------------------------------------------------------------

	private static int zarrAxisIndex( final List< Axis > axes, final String axisName )
	{
		if ( axes == null )
			return -1;
		for ( int i = 0; i < axes.size(); i++ )
		{
			if ( axisName.equals( axes.get( i ).name ) )
				return i;
		}
		return -1;
	}

	private static double[] getLevel0Scales( final MultiscalesEntry entry, final int numDimensions )
	{
		final double[] scales = findLevelScale( entry, 0 );
		if ( scales != null )
			return scales;
		final int n = entry.axes != null ? entry.axes.size() : numDimensions;
		final double[] fallback = new double[ n ];
		Arrays.fill( fallback, 1.0 );
		return fallback;
	}

	private static AffineTransform3D[] createTransforms( final MultiscalesEntry entry,
			final int numResolutionLevels, final double[] level0Scales )
	{
		final int[] spatialZarrIdx = {
				zarrAxisIndex( entry.axes, AxisCalibration.X ),
				zarrAxisIndex( entry.axes, AxisCalibration.Y ),
				zarrAxisIndex( entry.axes, AxisCalibration.Z )
		};
		final AffineTransform3D[] tr = new AffineTransform3D[ numResolutionLevels ];
		for ( int level = 0; level < numResolutionLevels; level++ )
		{
			final double[] scales = computeLevelScale( entry, level, level0Scales, spatialZarrIdx );
			final double[] translation = computeLevelTranslation( entry, level, spatialZarrIdx );
			final AffineTransform3D t = new AffineTransform3D();
			t.set( scales[ 0 ], 0, 0 );
			t.set( scales[ 1 ], 1, 1 );
			t.set( scales[ 2 ], 2, 2 );
			t.setTranslation( translation );
			tr[ level ] = t;
		}
		return tr;
	}

	/**
	 * Appends {@code intrinsicTo}, e.g. the multiscales-level transformation of an
	 * OME-Zarr v0.6 image (a rotation into "world"), to every level transform;
	 * no-op for {@code null}.
	 */
	private static void preConcatenate( final AffineTransform3D[] transforms, final AffineTransform3D intrinsicTo )
	{
		if ( intrinsicTo == null )
			return;
		for ( final AffineTransform3D t : transforms )
			t.preConcatenate( intrinsicTo );
	}

	private static double[] computeLevelScale( final MultiscalesEntry entry, final int level,
			final double[] level0Scales, final int[] spatialZarrIdx )
	{
		final double[] levelScale = findLevelScale( entry, level );
		if ( levelScale == null )
			return fallbackSpatialScale( level0Scales, spatialZarrIdx );

		final double[] scales = new double[ 3 ];
		for ( int d = 0; d < 3; d++ )
		{
			final int zi = spatialZarrIdx[ d ];
			if ( zi >= 0 && zi < levelScale.length )
				scales[ d ] = levelScale[ zi ];
			else
				scales[ d ] = fallbackScaleAtAxis( level0Scales, zi );
		}
		return scales;
	}

	/**
	 * Spatial (x, y, z) translation of {@code level} in physical world units, or
	 * all-zeros when the level has no translation transformation. Unlike scale, a
	 * missing translation has a well-defined neutral value (no offset), so the
	 * fallback is simply zero.
	 */
	private static double[] computeLevelTranslation( final MultiscalesEntry entry, final int level,
			final int[] spatialZarrIdx )
	{
		final double[] translation = new double[ 3 ];
		final double[] levelTranslation = findLevelTranslation( entry, level );
		if ( levelTranslation == null )
			return translation;

		for ( int d = 0; d < 3; d++ )
		{
			final int zi = spatialZarrIdx[ d ];
			if ( zi >= 0 && zi < levelTranslation.length )
				translation[ d ] = levelTranslation[ zi ];
		}
		return translation;
	}

	/**
	 * Scale array of the first {@link ScaleCoordinateTransformation} at
	 * {@code level} whose {@code scale} field is non-null, or {@code null} when the
	 * level doesn't exist or has no usable scale transformation. OME-Zarr datasets
	 * carry at most one scale transformation per level, so "first usable one" is
	 * observably the same as "the one".
	 * <p>
	 * Sonar's {@code S1168} ("return an empty array instead of null") does not
	 * apply: callers branch on the absence of a scale transformation and build a
	 * length-correct fallback in that branch; an empty array would silently take
	 * the "use it" path and produce a zero-extent dataset.
	 */
	@SuppressWarnings( "java:S1168" )
	private static double[] findLevelScale( final MultiscalesEntry entry, final int level )
	{
		if ( entry.datasets == null || entry.datasets.size() <= level )
			return null;
		final dev.zarr.conventions.ome.metadata.Dataset ds = entry.datasets.get( level );
		if ( ds.coordinateTransformations == null )
			return null;
		for ( final CoordinateTransformation ct : ds.coordinateTransformations )
		{
			if ( ct instanceof ScaleCoordinateTransformation )
			{
				final ScaleCoordinateTransformation scaleCt = ( ScaleCoordinateTransformation ) ct;
				if ( scaleCt.scale != null )
					return toDoubleArray( scaleCt.scale );
			}
		}
		return null;
	}

	/**
	 * Returns the resolved translation array of the first
	 * {@link TranslationCoordinateTransformation} at {@code level} whose
	 * {@code translation} field is non-null, or {@code null} when the level
	 * doesn't exist or has no usable translation transformation. {@code null}
	 * (rather than an empty array, cf. {@code S1168}) lets the caller treat an
	 * absent translation as a zero offset.
	 */
	@SuppressWarnings( "java:S1168" )
	private static double[] findLevelTranslation( final MultiscalesEntry entry, final int level )
	{
		if ( entry.datasets == null || entry.datasets.size() <= level )
			return null;
		final dev.zarr.conventions.ome.metadata.Dataset ds = entry.datasets.get( level );
		if ( ds.coordinateTransformations == null )
			return null;
		for ( final CoordinateTransformation ct : ds.coordinateTransformations )
		{
			if ( ct instanceof TranslationCoordinateTransformation )
			{
				final TranslationCoordinateTransformation translationCt = ( TranslationCoordinateTransformation ) ct;
				if ( translationCt.translation != null )
					return toDoubleArray( translationCt.translation );
			}
		}
		return null;
	}

	private static double[] toDoubleArray( final List< Double > values )
	{
		final double[] out = new double[ values.size() ];
		for ( int i = 0; i < out.length; i++ )
			out[ i ] = values.get( i );
		return out;
	}

	private static double[] fallbackSpatialScale( final double[] level0Scales, final int[] spatialZarrIdx )
	{
		final double[] scales = new double[ 3 ];
		for ( int d = 0; d < 3; d++ )
			scales[ d ] = fallbackScaleAtAxis( level0Scales, spatialZarrIdx[ d ] );
		return scales;
	}

	private static double fallbackScaleAtAxis( final double[] level0Scales, final int zarrIndex )
	{
		return zarrIndex >= 0 && zarrIndex < level0Scales.length ? level0Scales[ zarrIndex ] : 1.0;
	}

	private static AxisCalibration[] createAxisCalibrations( final List< Axis > zarrAxes, final double[] level0Scales )
	{
		if ( zarrAxes == null )
			return new AxisCalibration[ 0 ];
		final int n = zarrAxes.size();
		final AxisCalibration[] result = new AxisCalibration[ n ];
		for ( int zarrDim = 0; zarrDim < n; zarrDim++ )
		{
			final int imgDim = n - 1 - zarrDim;
			final Axis axis = zarrAxes.get( zarrDim );
			final String unit = axis.unit != null ? axis.unit : "";
			result[ imgDim ] = new AxisCalibration( axis.name, unit, level0Scales[ zarrDim ] );
		}
		return result;
	}

	// ---------------------------------------------------------------------
	// Type mapping / utility
	// ---------------------------------------------------------------------

	@SuppressWarnings( "unchecked" )
	private static < T extends NativeType< T > & RealType< T > > T typeForZarrDataType( final ucar.ma2.DataType dt )
	{
		if ( dt == ucar.ma2.DataType.FLOAT )
			return ( T ) new FloatType();
		if ( dt == ucar.ma2.DataType.DOUBLE )
			return ( T ) new DoubleType();
		if ( dt == ucar.ma2.DataType.BYTE )
			return ( T ) new ByteType();
		if ( dt == ucar.ma2.DataType.UBYTE )
			return ( T ) new UnsignedByteType();
		if ( dt == ucar.ma2.DataType.SHORT )
			return ( T ) new ShortType();
		if ( dt == ucar.ma2.DataType.USHORT )
			return ( T ) new UnsignedShortType();
		if ( dt == ucar.ma2.DataType.INT )
			return ( T ) new IntType();
		if ( dt == ucar.ma2.DataType.UINT )
			return ( T ) new UnsignedIntType();
		if ( dt == ucar.ma2.DataType.LONG )
			return ( T ) new LongType();
		if ( dt == ucar.ma2.DataType.ULONG )
			return ( T ) new UnsignedLongType();
		throw new IllegalArgumentException( "Unsupported zarr data type: " + dt );
	}

	private static long[] reverseToLong( final long[] arr )
	{
		final long[] out = new long[ arr.length ];
		for ( int i = 0; i < arr.length; i++ )
			out[ i ] = arr[ arr.length - 1 - i ];
		return out;
	}

	private static int[] reverseToInt( final int[] arr )
	{
		final int[] out = new int[ arr.length ];
		for ( int i = 0; i < arr.length; i++ )
			out[ i ] = arr[ arr.length - 1 - i ];
		return out;
	}

	private static String[] reverse( final String[] arr )
	{
		final String[] out = new String[ arr.length ];
		for ( int i = 0; i < arr.length; i++ )
			out[ i ] = arr[ arr.length - 1 - i ];
		return out;
	}
}
