/*-
 * #%L
 * OME-Zarr reader based on N5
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
package ome.zarr.n5;

import net.imglib2.IterableInterval;
import net.imglib2.cache.img.CachedCellImg;
import net.imglib2.img.basictypeaccess.AccessFlags;
import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.type.NativeType;
import net.imglib2.type.numeric.RealType;
import net.imglib2.util.Cast;

import org.janelia.saalfeldlab.n5.DataType;
import org.janelia.saalfeldlab.n5.DatasetAttributes;
import org.janelia.saalfeldlab.n5.N5Exception;
import org.janelia.saalfeldlab.n5.N5Reader;
import org.janelia.saalfeldlab.n5.imglib2.N5Utils;
import org.janelia.saalfeldlab.n5.universe.N5DatasetDiscoverer;
import org.janelia.saalfeldlab.n5.universe.N5Factory;
import org.janelia.saalfeldlab.n5.universe.N5TreeNode;
import org.janelia.saalfeldlab.n5.universe.metadata.N5Metadata;
import org.janelia.saalfeldlab.n5.universe.metadata.N5MetadataParser;
import org.janelia.saalfeldlab.n5.universe.metadata.SpatialMetadataGroup;
import org.janelia.saalfeldlab.n5.universe.metadata.axes.Axis;
import org.janelia.saalfeldlab.n5.universe.metadata.ome.ngff.NgffSingleScaleAxesMetadata;
import org.janelia.saalfeldlab.n5.universe.metadata.ome.ngff.OmeNgffMetadata;
import org.janelia.saalfeldlab.n5.universe.metadata.ome.ngff.OmeNgffMetadataParser;
import org.janelia.saalfeldlab.n5.universe.metadata.ome.ngff.OmeNgffMultiScaleMetadata;
import org.janelia.saalfeldlab.n5.zarr.v3.ZarrV3DatasetAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;

import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProviderChain;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

import ome.zarr.imglib2.AbstractPyramidBackend;
import ome.zarr.imglib2.util.Affine3DUtils;
import ome.zarr.imglib2.s3.AwsProfiles;
import ome.zarr.imglib2.s3.S3Endpoints;
import ome.zarr.imglib2.PyramidBackend;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.CellCacheConfig;
import ome.zarr.imglib2.ReadOptions;
import ome.zarr.imglib2.util.ZarrUtils;
import ome.zarr.imglib2.exceptions.MultiImageDatasetException;
import ome.zarr.imglib2.exceptions.NotAMultiscaleImageException;
import ome.zarr.imglib2.exceptions.StoreAccessException;
import ome.zarr.imglib2.exceptions.UnsupportedOmeVersionException;
import ome.zarr.imglib2.exceptions.ZipArchiveUnsupportedException;
import ome.zarr.imglib2.metadata.AxisCalibration;
import ome.zarr.imglib2.metadata.ImageLabel;
import ome.zarr.imglib2.metadata.Omero;

/**
 * {@link PyramidBackend} that reads OME-Zarr images with the N5 universe
 * library. Supports OME-Zarr v0.3, v0.4, and v0.5 (N5 reads Zarr v2 and the
 * Zarr v3 variant used by v0.5).
 */
public class N5PyramidBackend extends AbstractPyramidBackend
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	/** The group below an image that holds its label images. */
	private static final String LABELS_GROUP = "labels";

	/** The attribute of that group listing the label image names. */
	private static final String LABELS_KEY = "labels";

	/**
	 * Reads free-form label property values, keeping integral numbers as
	 * {@code Long} rather than Gson's default {@code Double}.
	 */
	private static final Gson PROPERTY_VALUES_GSON = new GsonBuilder()
			.setObjectToNumberStrategy( ToNumberPolicy.LONG_OR_DOUBLE )
			.create();

	/**
	 * Maps a per-label property object, whose keys besides {@code label-value}
	 * are free-form, onto {@link ImageLabel.Property}.
	 */
	private static final Gson IMAGE_LABEL_GSON = new GsonBuilder()
			.registerTypeAdapter( ImageLabel.Property.class, ( JsonDeserializer< ImageLabel.Property > ) ( json, type, context ) -> {
				final JsonObject object = json.getAsJsonObject().deepCopy();
				final int labelValue = object.remove( "label-value" ).getAsInt();
				final Map< String, Object > values = PROPERTY_VALUES_GSON
						.fromJson( object, new TypeToken< Map< String, Object > >()
						{}.getType() );
				return new ImageLabel.Property( labelValue, values );
			} )
			.create();

	/** Display name of this backend, used in user-facing messages. */
	private static final String NAME = "N5";

	/**
	 * What n5-universe's {@code OmeNgffMetadataParser} reads.
	 */
	private static final Set< String > SUPPORTED_OME_VERSIONS =
			Collections.unmodifiableSet( new HashSet<>( Arrays.asList( "0.3", "0.4", "0.5" ) ) );

	public N5PyramidBackend()
	{
		super();
	}

	/**
	 * @param awsProfile the AWS profile for {@code s3:} URIs and for {@code http(s):} URLs
	 *   of S3 buckets that refuse anonymous access, or {@code null} for the AWS SDK
	 *   default; see {@link AbstractPyramidBackend#AbstractPyramidBackend(String)}
	 */
	public N5PyramidBackend( final String awsProfile )
	{
		super( awsProfile );
	}

	/**
	 * Convenience entry point for reading an OME-Zarr image with the N5 backend
	 * without first constructing a backend instance. Equivalent to
	 * {@code new N5PyramidBackend().read( inputUri )}.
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
		return new N5PyramidBackend().read( inputUri );
	}

	@Override
	public String getName()
	{
		return NAME;
	}

	@Override
	public Set< String > supportedOmeVersions()
	{
		return SUPPORTED_OME_VERSIONS;
	}

	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > readMultiscale( final URI inputUri,
			final ReadOptions options )
	{
		final N5Reader reader;
		final N5TreeNode treeNode = new N5TreeNode( "" );
		final OmeNgffMetadata metadata;
		try
		{
			reader = openReader( inputUri );
			ensureOmeVersionSupported( readOmeVersion( reader ), inputUri, options );
			metadata = readMetadata( reader, treeNode, inputUri );
		}
		catch ( N5Exception e )
		{
			// Store-level failure (e.g., S3 auth failure, missing bucket, network
			// error) before we could reach the dataset. Wrap in a backend-agnostic
			// exception.
			throw new StoreAccessException( inputUri.toString(), e );
		}
		final Multiscale multiscale = buildMultiscale( metadata, 0 );
		final Omero omero = readOmeroMetadata( reader, treeNode );
		final ImageLabel labelMetadata = readImageLabel( reader, treeNode );

		final SpatialMetadataGroup< ? > spatialMetadata = Cast.unchecked( metadata );
		final AffineTransform3D[] transforms = spatialMetadata.spatialTransforms3d();
		if ( !Affine3DUtils.isScaling( transforms[ 0 ], 0.01d ) )
			logger.warn( "The affine transform is not a strict scaling transform. This may cause problems with the image viewer." );
		final T type = N5Utils.type( multiscale.getDataType() );
		final String name = multiscale.getName();
		final int numResolutionLevels = multiscale.numResolutionLevels();

		final CachedCellImg< T, ? >[] cachedCellImgs = Cast.unchecked( new CachedCellImg[ numResolutionLevels ] );
		for ( final ResolutionLevel level : multiscale.getLevels() )
		{
			cachedCellImgs[ level.index ] = openCellImg( reader, level.datasetPath, options );
		}

		final AxisCalibration[][] axesPerLevel = new AxisCalibration[ numResolutionLevels ][];
		for ( final ResolutionLevel level : multiscale.getLevels() )
		{
			axesPerLevel[ level.index ] = createAxisCalibrations( level );
		}

		return PyramidContents.< T >builder()
				.name( name )
				.type( type )
				.transforms( transforms )
				.cachedCellImgs( cachedCellImgs )
				.axesPerLevel( axesPerLevel )
				.omero( omero )
				.labelMetadata( labelMetadata )
				.build();
	}

	private N5Reader openReader( final URI uri )
	{
		if ( uri == null )
			throw new IllegalArgumentException( NO_LOCATION_MESSAGE );
		// N5-universe has no ZIP store, and its format detection would call the
		// archive "not OME-Zarr", so refuse it up front with the real cause.
		if ( ZarrUtils.isOzxArchive( uri ) )
			throw new ZipArchiveUnsupportedException( uri.toString(), NAME );

		final N5Factory factory = new N5Factory();
		if ( usesAwsConfiguration( uri ) )
			factory.s3Configuration( this::configureS3 );
		return factory.openReader( uri.toString() );
	}

	/**
	 * {@code s3:} URIs always get the S3 configuration, so a named profile supplies region,
	 * {@code endpoint_url} and keys. An {@code http(s):} URL gets it only with a named profile
	 * and only if its bucket refuses anonymous access. Otherwise N5 detects S3 on its own, with
	 * the SDK default credentials, because a profile's keys sent to a public bucket on another
	 * endpoint make it refuse the request.
	 */
	private boolean usesAwsConfiguration( final URI uri )
	{
		if ( "s3".equalsIgnoreCase( uri.getScheme() ) )
			return true;
		return getAwsProfile() != null && S3Endpoints.isPrivateBucket( uri );
	}

	/**
	 * Without a profile only the region default is set, so N5 keeps its own
	 * anonymous-first credentials probe. That probe falls back to the SDK default
	 * profile, not to the configured one, so a named profile brings its own
	 * credentials chain.
	 */
	private void configureS3( final S3ClientBuilder builder )
	{
		final String awsProfile = getAwsProfile();
		if ( awsProfile == null || !AwsProfiles.hasRegion( awsProfile ) )
			builder.region( Region.US_EAST_1 );
		if ( awsProfile == null )
			return;
		// Makes the client read region and endpoint_url from that profile.
		builder.overrideConfiguration( overrides -> overrides.defaultProfileName( awsProfile ) );
		builder.credentialsProvider( AwsCredentialsProviderChain.builder()
				.credentialsProviders( DefaultCredentialsProvider.builder().profileName( awsProfile ).build(),
						AnonymousCredentialsProvider.create() )
				.build() );
	}

	/**
	 * The OME-Zarr version the dataset declares: {@code ome.version} for v0.5
	 * and later, {@code multiscales[0].version} for v0.4 and earlier, or
	 * {@code null} if neither is set.
	 */
	private static String readOmeVersion( final N5Reader reader )
	{
		final String version = reader.getAttribute( "", "ome/version", String.class );
		return version != null ? version : reader.getAttribute( "", "multiscales[0]/version", String.class );
	}

	private OmeNgffMetadata readMetadata( final N5Reader reader, final N5TreeNode node, final URI inputUri )
	{
		final OmeNgffMetadata metadata = readMetadataOrNull( reader, node );
		if ( metadata == null )
		{
			if ( isBioformats2rawLayout( reader ) )
				throw new MultiImageDatasetException( inputUri.toString() );
			throw new NotAMultiscaleImageException( inputUri.toString() );
		}
		return metadata;
	}

	/**
	 * Parses OME-NGFF multiscales metadata at {@code node}, or returns
	 * {@code null} when the node carries none (a bare array, or a group that is
	 * not a multiscales group). Unlike {@link #readMetadata}, this never throws
	 * for a missing multiscale, so callers walking to a parent can fall back
	 * cleanly.
	 */
	private OmeNgffMetadata readMetadataOrNull( final N5Reader reader, final N5TreeNode node )
	{
		final List< N5MetadataParser< ? > > parsers = Collections.singletonList( new OmeNgffMetadataParser( reader ) );
		N5DatasetDiscoverer.parseMetadataShallow( reader, node, parsers, parsers );
		final N5Metadata n5Metadata = node.getMetadata();
		return n5Metadata == null ? null : Cast.unchecked( n5Metadata );
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Parses the parent's OME-NGFF multiscales metadata and matches
	 * {@code arrayUri} against the dataset path of each resolution level.
	 */
	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadLevelFromParent(
			final URI parentUri, final URI arrayUri, final ReadOptions options )
	{
		final OmeNgffMetadata parentMetadata;
		final Multiscale multiscale;
		final Omero omero;
		// the reader that backs the returned image is opened separately below and must stay open.
		try (N5Reader readerForParent = openReader( parentUri ))
		{
			ensureOmeVersionSupported( readOmeVersion( readerForParent ), parentUri, options );
			final N5TreeNode node = new N5TreeNode( "" );
			parentMetadata = readMetadataOrNull( readerForParent, node );
			if ( parentMetadata == null )
				return null;
			multiscale = buildMultiscale( parentMetadata, 0 );
			omero = readOmeroMetadata( readerForParent, node );
		}
		catch ( UnsupportedOmeVersionException e )
		{
			throw e;
		}
		catch ( RuntimeException e )
		{
			logger.debug( "Parent of {} is not a usable multiscales group: {}", arrayUri, e.getMessage() );
			return null;
		}
		final ResolutionLevel matched = levelForChild( multiscale, arrayUri );
		if ( matched == null )
		{
			logger.debug( "Parent multiscales at {} does not list child array {}", parentUri, arrayUri );
			return null;
		}
		final SpatialMetadataGroup< ? > spatialMetadata = Cast.unchecked( parentMetadata );
		final AffineTransform3D transform = spatialMetadata.spatialTransforms3d()[ matched.index ];
		final T type = N5Utils.type( multiscale.getDataType() );
		final CachedCellImg< T, ? > img = openCellImg( openReader( parentUri ), matched.datasetPath, options ); // NB: The parent's reader plus the match level's dataset path read the dropped array itself here.
		return PyramidContents.singleLevel( multiscale.getName(), type, transform, img, createAxisCalibrations( matched ), omero );
	}

	/**
	 * The default {@link CellCacheConfig#softRef()} keeps {@code N5Utils.openVolatile},
	 * which also opens N5 label multisets. Every other cell cache goes through the
	 * {@code LoaderCache} factory of {@code N5Utils.open}.
	 */
	private static < T extends NativeType< T > > CachedCellImg< T, ? > openCellImg( final N5Reader reader,
			final String datasetPath, final ReadOptions options )
	{
		final CellCacheConfig cellCacheConfig = options.getCellCacheConfig();
		if ( cellCacheConfig.equals( CellCacheConfig.softRef() ) )
			return N5Utils.openVolatile( reader, datasetPath );
		return N5Utils.open( reader, datasetPath, ( Consumer< IterableInterval< T > > ) img -> {},
				dataType -> cellCacheConfig.createLoaderCache(), AccessFlags.setOf( AccessFlags.VOLATILE ) );
	}

	private static ResolutionLevel levelForChild( final Multiscale multiscale, final URI arrayUri )
	{
		for ( final ResolutionLevel level : multiscale.getLevels() )
			if ( ZarrUtils.isChildPath( arrayUri, level.datasetPath ) )
				return level;
		return null;
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Takes the axis names from the array's {@code dimension_names} (see
	 * {@link #readAxisNames}), which only a Zarr v3 array has; a Zarr v2 array
	 * therefore declines.
	 */
	@Override
	protected < T extends NativeType< T > & RealType< T > > PyramidContents< T > tryReadArrayNodeOnly( final URI arrayUri,
			final ReadOptions options )
	{
		final DatasetAttributes attributes;
		// The reader that backs the returned image is opened separately below and must stay open.
		try (N5Reader metadataReader = openReader( arrayUri ))
		{
			attributes = metadataReader.getDatasetAttributes( "" );
		}
		catch ( RuntimeException e )
		{
			throw new NotAMultiscaleImageException( arrayUri.toString(), e );
		}
		if ( attributes == null ) // not an array (e.g. a group, or a plain directory)
			throw new NotAMultiscaleImageException( arrayUri.toString() );
		final String[] axisNames = readAxisNames( attributes );
		if ( axisNames.length == 0 )
			return null;
		final DataType dataType = attributes.getDataType();
		final T type = N5Utils.type( dataType );
		final AxisCalibration[] axes = AxisCalibration.createPlaceholderCalibration( axisNames );
		final CachedCellImg< T, ? > img = openCellImg( openReader( arrayUri ), "", options );
		return PyramidContents.singleLevelWithPlaceholderCalibration( ZarrUtils.lastSegment( arrayUri ), type, img, axes );
	}

	/**
	 * Axis names of the array's Zarr v3 {@code dimension_names}, or an empty array
	 * when it has none — a Zarr v2 array (which has no such field) or a v3 array
	 * that omits it.
	 * <p>
	 * NB: {@code dimension_names} is part of the Zarr v3 array metadata, not of the
	 * user attributes, so it is only reachable through the dataset attributes;
	 * {@link N5Reader#getAttribute} does not see it. n5-zarr already reverses the
	 * names into the imglib2 F-order that
	 * {@link AxisCalibration#createPlaceholderCalibration}
	 * expects, so no further reversal is needed here.
	 */
	private static String[] readAxisNames( final DatasetAttributes attributes )
	{
		if ( attributes instanceof ZarrV3DatasetAttributes )
		{
			final String[] names = ( ( ZarrV3DatasetAttributes ) attributes ).getDimensionNames();
			if ( names != null )
				return names;
		}
		return new String[ 0 ];
	}

	private static boolean isBioformats2rawLayout( final N5Reader reader )
	{
		try
		{
			final JsonElement ome = reader.getAttribute( "", "ome", JsonElement.class );
			return ome != null && ome.isJsonObject() && ome.getAsJsonObject().has( "bioformats2raw.layout" );
		}
		catch ( final RuntimeException e )
		{
			logger.debug( "Could not read 'ome' attribute: {}", e.getMessage() );
			return false;
		}
	}

	private static Multiscale buildMultiscale( final OmeNgffMetadata metadata, final int multiscaleIndex )
	{
		final OmeNgffMultiScaleMetadata ms = metadata.multiscales[ multiscaleIndex ];
		final NgffSingleScaleAxesMetadata[] children = ms.getChildrenMetadata();
		if ( children == null || children.length == 0 || children[ 0 ] == null )
			throw new NotAMultiscaleImageException( "Multiscale metadata does not contain any children attributes." );
		final List< ResolutionLevel > levels = new ArrayList<>();
		for ( int i = 0; i < children.length; i++ )
			levels.add( new ResolutionLevel( children[ i ].getPath(), i, children[ i ].getAxes(), children[ i ].getScale() ) );
		return new Multiscale( ms.name, levels, children[ 0 ].getAttributes().getDataType() );
	}

	private static Omero readOmeroMetadata( final N5Reader reader, final N5TreeNode node )
	{
		return new Gson().fromJson( readOmeAttribute( reader, node.getPath(), "omero" ), Omero.class );
	}

	/**
	 * Reads the {@code image-label} metadata, or returns {@code null} if it is
	 * absent or malformed: it only adds display hints, so it must not keep the
	 * image from opening.
	 */
	private static ImageLabel readImageLabel( final N5Reader reader, final N5TreeNode node )
	{
		try
		{
			return IMAGE_LABEL_GSON.fromJson( readOmeAttribute( reader, node.getPath(), "image-label" ), ImageLabel.class );
		}
		catch ( RuntimeException e )
		{
			logger.warn( "Ignoring unreadable image-label metadata: {}", e.getMessage() );
			return null;
		}
	}

	/**
	 * An OME attribute of the group at {@code path}: under {@code ome} since
	 * OME-Zarr 0.5, at the top level before.
	 */
	private static JsonElement readOmeAttribute( final N5Reader reader, final String path, final String key )
	{
		final JsonElement base = reader.getAttribute( path, "", JsonElement.class );
		final boolean underOme = base != null && base.isJsonObject() && base.getAsJsonObject().has( "ome" );
		return reader.getAttribute( path, underOme ? "ome/" + key : key, JsonElement.class );
	}

	@Override
	protected List< String > readLabelImageNames( final URI imageUri, final ReadOptions options )
	{
		try (N5Reader reader = openReader( imageUri ))
		{
			if ( !reader.exists( LABELS_GROUP ) )
				return Collections.emptyList();
			final String[] names = new Gson().fromJson( readOmeAttribute( reader, LABELS_GROUP, LABELS_KEY ), String[].class );
			return names == null ? Collections.emptyList() : Arrays.asList( names );
		}
		catch ( N5Exception e )
		{
			throw new StoreAccessException( imageUri.toString(), e );
		}
	}

	// ---------------------------------------------------------------------
	// Axis configuration
	// ---------------------------------------------------------------------

	private static AxisCalibration[] createAxisCalibrations( final ResolutionLevel level )
	{
		if ( level.axes == null )
			return new AxisCalibration[ 0 ];
		final AxisCalibration[] result = new AxisCalibration[ level.axes.length ];
		for ( int i = 0; i < level.axes.length; i++ )
			result[ i ] = new AxisCalibration( level.axes[ i ].getName(), level.axes[ i ].getUnit(), level.scales[ i ] );
		return result;
	}

	// ---------------------------------------------------------------------
	// Multiscale / level value types
	// ---------------------------------------------------------------------

	private static class Multiscale
	{
		private final String name;

		private final List< ResolutionLevel > resolutionLevels;

		private final DataType dataType;

		private Multiscale( final String name, final List< ResolutionLevel > levels, final DataType dataType )
		{
			this.name = name;
			this.resolutionLevels = levels;
			this.dataType = dataType;
		}

		String getName()
		{
			return name;
		}

		int numResolutionLevels()
		{
			return resolutionLevels.size();
		}

		List< ResolutionLevel > getLevels()
		{
			return resolutionLevels;
		}

		DataType getDataType()
		{
			return dataType;
		}
	}

	private static class ResolutionLevel
	{
		private final String datasetPath;

		private final int index;

		private final Axis[] axes;

		private final double[] scales;

		private ResolutionLevel( final String datasetPath, final int index, final Axis[] axes, final double[] scales )
		{
			this.datasetPath = datasetPath;
			this.index = index;
			this.axes = axes;
			this.scales = scales;
		}
	}
}
