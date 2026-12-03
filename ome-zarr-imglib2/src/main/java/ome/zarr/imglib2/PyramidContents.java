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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.imglib2.cache.img.CachedCellImg;
import net.imglib2.img.Img;
import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.type.NativeType;
import net.imglib2.type.numeric.RealType;
import net.imglib2.util.Cast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ome.zarr.imglib2.metadata.AxisCalibration;
import ome.zarr.imglib2.metadata.ImageLabel;
import ome.zarr.imglib2.metadata.Omero;
import ome.zarr.imglib2.util.ImageSizes;

/**
 * Immutable snapshot of everything a {@link PyramidBackend} produces when
 * reading an OME-Zarr multi-resolution image, <b>except for pixel data</b>: the
 * images are lazily loaded views of the store, so they are shared rather than
 * copied, and every call of {@link #asImg(int)} returns the same instance.
 * Pixel writes therefore show up for every user of these contents and live in
 * memory only, so they may be lost when the cache frees memory.
 * <p>
 * Resolution levels are indexed from {@code 0} (the highest resolution) to
 * {@link #smallestResolutionLevel()}.
 * The imglib2 axis indices follow F-order (x, y, z, c, t), the order produced
 * after the backend has reversed any zarr C-order shapes.
 * <p>
 * The resolution-level count and the per-axis sizes are derived on demand from
 * the full-resolution image and its axis list ({@code asImg( 0 )} and
 * {@code axes( 0 )}), rather than stored, so {@link #numDimensions()},
 * {@link #numChannels()}, {@link #numTimepoints()} and {@link #axisIndex} cannot
 * disagree with one another. The constructor enforces the one cross-axis
 * invariant they all rely on: the axis list and the image have the same number
 * of dimensions. It also checks that images, transforms and axis lists cover the
 * same number of resolution levels.
 *
 * @param <T> pixel type
 */
public final class PyramidContents< T extends NativeType< T > & RealType< T > >
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	/**
	 * Returned by {@link #suggestResolutionLevel} when no resolution level matches
	 * the requested width.
	 */
	public static final int NO_MATCHING_LEVEL = -1;

	private final String name;

	private final T type;

	private final AffineTransform3D[] transforms;

	private final CachedCellImg< T, ? >[] cachedCellImgs;

	private final AxisCalibration[][] axesPerLevel;

	private final Omero omero;

	private final ImageLabel labelMetadata;

	private final List< String > labelImageNames;

	private final boolean hasPlaceholderCalibration;

	private PyramidContents( final Builder< T > b )
	{
		this.name = b.name;
		this.type = b.type;
		this.transforms = new AffineTransform3D[ b.transforms.length ];
		for ( int level = 0; level < transforms.length; level++ )
			transforms[ level ] = b.transforms[ level ].copy();
		this.cachedCellImgs = b.cachedCellImgs.clone();
		this.axesPerLevel = new AxisCalibration[ b.axesPerLevel.length ][];
		for ( int level = 0; level < axesPerLevel.length; level++ )
			axesPerLevel[ level ] = b.axesPerLevel[ level ].clone();
		this.omero = b.omero;
		this.labelMetadata = b.labelMetadata;
		this.labelImageNames = Collections.emptyList();
		this.hasPlaceholderCalibration = b.hasPlaceholderCalibration;

		if ( transforms.length != cachedCellImgs.length || axesPerLevel.length != cachedCellImgs.length )
			throw new IllegalArgumentException( "Level counts differ: " + cachedCellImgs.length + " images, "
					+ transforms.length + " transforms, " + axesPerLevel.length + " axis lists." );

		final int numDimensions = cachedCellImgs[ 0 ].numDimensions();
		if ( axesPerLevel[ 0 ].length != numDimensions )
			throw new IllegalArgumentException( "Full-resolution axis count (" + axesPerLevel[ 0 ].length
					+ ") does not match the number of image dimensions (" + numDimensions + ")." );
	}

	private PyramidContents( final PyramidContents< T > other, final String name, final List< String > labelImageNames )
	{
		this.name = name;
		this.type = other.type;
		this.transforms = other.transforms;
		this.cachedCellImgs = other.cachedCellImgs;
		this.axesPerLevel = other.axesPerLevel;
		this.omero = other.omero;
		this.labelMetadata = other.labelMetadata;
		this.hasPlaceholderCalibration = other.hasPlaceholderCalibration;
		this.labelImageNames = Collections.unmodifiableList( new ArrayList<>( labelImageNames ) );
	}

	/**
	 * A copy with the given label image names. Package-private:
	 * {@link AbstractPyramidBackend#read} discovers them for every backend.
	 */
	PyramidContents< T > withLabelImageNames( final List< String > labelImageNames )
	{
		return new PyramidContents<>( this, name, labelImageNames );
	}

	/**
	 * A copy with another {@link #name()}, sharing the pixel data. E.g. a label image
	 * read on its own carries the name of its multiscales metadata, while its parent
	 * image lists it under the name it is known by there.
	 *
	 * @param name the new name
	 * @return the copy
	 */
	public PyramidContents< T > withName( final String name )
	{
		return new PyramidContents<>( this, name, labelImageNames );
	}

	/**
	 * Dataset name.
	 *
	 * @return the dataset name
	 */
	public String name()
	{
		return name;
	}

	/**
	 * Pixel type, as a new instance on every call.
	 *
	 * @return the pixel type
	 */
	public T type()
	{
		return type.createVariable();
	}

	/**
	 * Whether the scale and unit in {@link #axes(int)} are placeholders that no
	 * part of the dataset states, rather than real calibration (see
	 * {@link AxisCalibration#createPlaceholderCalibration}).
	 * <p>
	 * {@code true} only for a single array read from its own axis names alone,
	 * with no parent multiscales group to supply a scale or unit.
	 *
	 * @return whether the calibration is a placeholder
	 */
	public boolean hasPlaceholderCalibration()
	{
		return hasPlaceholderCalibration;
	}

	/**
	 * Transform from the image coordinates of the given resolution level to the
	 * shared physical world coordinate system, as a new copy on every call.
	 * <p>
	 * <b>Source</b> coordinates are the discrete pixel/voxel coordinates of
	 * the resolution level, in imglib2 F-order (x, y, z). <b>Target</b> coordinates
	 * are a single physical world space — in the spatial axes' unit (see
	 * {@link #axes(int)}) — shared by all levels, so that every level overlays
	 * correctly when displayed together. The transform combines the level's voxel
	 * spacing (scale) with its origin offset (translation) in that world space.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the level-to-world transform
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public AffineTransform3D transform( final int resolutionLevel )
	{
		return transforms[ resolutionLevel ].copy();
	}

	/**
	 * Axes of the image at the given resolution level, unmodifiable and indexed
	 * like the image's dimensions (imglib2 F-order).
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the axes
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public List< AxisCalibration > axes( final int resolutionLevel )
	{
		return Collections.unmodifiableList( Arrays.asList( axesPerLevel[ resolutionLevel ] ) );
	}

	/**
	 * OMERO rendering metadata, or {@code null} if unavailable.
	 *
	 * @return the OMERO metadata, or {@code null}
	 */
	public Omero omero()
	{
		return omero;
	}

	/**
	 * The OMERO channels, one per image channel and in channel order.
	 * <p>
	 * Empty if there is no OMERO metadata, or if it lists a different number of channels than
	 * {@link #numChannels()}, which is logged as a warning. Callers therefore test
	 * {@link List#isEmpty()}, not for {@code null}.
	 *
	 * @return the OMERO channels, possibly empty
	 */
	public List< Omero.Channel > omeroChannels()
	{
		if ( omero == null || omero.channels() == null || omero.channels().isEmpty() )
			return Collections.emptyList();
		if ( omero.channels().size() != numChannels() )
		{
			logger.warn(
					"The number of channels in the Omero metadata ({}) does not match the number of channels in the dataset ({}). Channel properties will not be applied.",
					omero.channels().size(), numChannels() );
			return Collections.emptyList();
		}
		return omero.channels();
	}

	/**
	 * The {@code image-label} metadata of a label image (colors, per-label
	 * properties, source image), or {@code null} if unavailable. {@code null}
	 * does not mean the image is not a label image: the specification only
	 * recommends this metadata.
	 *
	 * @return the label metadata, or {@code null}
	 */
	public ImageLabel labelMetadata()
	{
		return labelMetadata;
	}

	/**
	 * Names of the label images of this image, as listed by its {@code labels/}
	 * group, unmodifiable. Each one is a multiscale image at
	 * {@code labels/<name>} below this image, read like any other image.
	 * <p>
	 * Empty if the image has no labels, if it is itself a label image (one with
	 * {@link #labelMetadata()}), if it was read as a single resolution level, and
	 * for zipped archives ({@code .ozx}), whose label images cannot be addressed
	 * yet.
	 *
	 * @return the label image names, possibly empty
	 */
	public List< String > labelImageNames()
	{
		return labelImageNames;
	}

	/**
	 * Number of resolution levels in the pyramid.
	 *
	 * @return the number of resolution levels
	 */
	public int numResolutionLevels()
	{
		return cachedCellImgs.length;
	}

	/**
	 * Index of the coarsest resolution level, i.e., the smallest image of the
	 * pyramid: {@code numResolutionLevels() - 1}.
	 *
	 * @return the index of the coarsest level
	 */
	public int smallestResolutionLevel()
	{
		return cachedCellImgs.length - 1;
	}

	/**
	 * Full-resolution image (resolution level 0). Same as
	 * {@link #asLargestImg()}.
	 * <p>
	 * The dimensions are in imglib2 F-order — a subset of (x, y, z, c, t) — so use
	 * {@link #axisIndex} / {@link #hasAxis} together with {@link #axes(int)} to
	 * map dimension indices to logical axes.
	 * <p>
	 * The image is shared, not copied: pixel writes show up for every user of
	 * these contents and live in memory only, so they may be lost when the cache
	 * frees memory.
	 *
	 * @return the full-resolution image
	 */
	public Img< T > asImg()
	{
		return asLargestImg();
	}

	/**
	 * Largest image of the pyramid, i.e., the full-resolution level {@code 0}. See
	 * {@link #asImg()} for the axis ordering.
	 * <p>
	 * The image is shared, not copied: pixel writes show up for every user of
	 * these contents and live in memory only, so they may be lost when the cache
	 * frees memory.
	 *
	 * @return the full-resolution image
	 */
	public Img< T > asLargestImg()
	{
		return asImg( 0 );
	}

	/**
	 * Smallest image of the pyramid, i.e., the coarsest level
	 * {@link #smallestResolutionLevel()}. For a single-level pyramid this is the
	 * same image as {@link #asLargestImg()}. See {@link #asImg()} for the axis
	 * ordering.
	 * <p>
	 * The image is shared, not copied: pixel writes show up for every user of
	 * these contents and live in memory only, so they may be lost when the cache
	 * frees memory.
	 *
	 * @return the coarsest image
	 */
	public Img< T > asSmallestImg()
	{
		return asImg( smallestResolutionLevel() );
	}

	/**
	 * Image at the given resolution level ({@code 0} = highest resolution). See
	 * {@link #asImg()} for the axis ordering; {@link #suggestResolutionLevel} can
	 * pick a level by preferred width.
	 * <p>
	 * The image is shared, not copied: pixel writes show up for every user of
	 * these contents and live in memory only, so they may be lost when the cache
	 * frees memory.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the image at that level
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public Img< T > asImg( final int resolutionLevel )
	{
		if ( resolutionLevel < 0 || resolutionLevel >= cachedCellImgs.length )
			throw new IndexOutOfBoundsException( "Invalid resolution level: " + resolutionLevel
					+ " (numResolutionLevels = " + cachedCellImgs.length + ")" );
		return cachedCellImgs[ resolutionLevel ];
	}

	/**
	 * Drops every loaded chunk of every resolution level, so the next access reads
	 * the storage again and sees chunks that were added, changed or removed since.
	 * Pixel which had been modified are discarded with them.
	 */
	public void invalidateCachedPixels()
	{
		for ( final CachedCellImg< T, ? > img : cachedCellImgs )
			img.getCache().invalidateAll();
	}

	/**
	 * Number of imglib2 dimensions of the full-resolution image. This is the
	 * count of axes that are actually present (a subset of x, y, z, c, t), and
	 * therefore the upper bound on every axis index reported by this class.
	 *
	 * @return the number of dimensions
	 */
	public int numDimensions()
	{
		return cachedCellImgs[ 0 ].numDimensions();
	}

	/**
	 * Extent of the full-resolution image along the channel axis, or {@code 1} if
	 * the image has no channel axis.
	 * <p>
	 * This is an independent per-axis extent, <em>not</em> a component of
	 * {@link #numDimensions()}. The {@code 1} returned for an absent axis is a
	 * virtual count, so {@code numChannels()} alone cannot distinguish "no channel
	 * axis" from "a channel axis of size 1" — use {@link #hasAxis} for that.
	 *
	 * @return the number of channels
	 */
	public int numChannels()
	{
		return ( int ) sizeAlongAxis( AxisCalibration.C );
	}

	/**
	 * Extent of the full-resolution image along the time axis, or {@code 1} if the
	 * image has no time axis. Same caveats as {@link #numChannels()}.
	 *
	 * @return the number of timepoints
	 */
	public int numTimepoints()
	{
		return ( int ) sizeAlongAxis( AxisCalibration.T );
	}

	/**
	 * One label per channel.
	 * Derived from the OMERO channel metadata when available and consistent with
	 * {@link #numChannels()}, otherwise falling back to the dataset {@link #name()}.
	 *
	 * @return one label per channel
	 */
	public String[] channelLabels()
	{
		final List< Omero.Channel > omeroChannels = omeroChannels();
		final String[] labels = new String[ numChannels() ];
		for ( int i = 0; i < labels.length; i++ )
			labels[ i ] = omeroChannels.isEmpty() ? name : omeroChannels.get( i ).label();
		return labels;
	}

	/**
	 * imglib2 F-order index of the axis with the given OME-Zarr name
	 * ({@link AxisCalibration#X}, {@link AxisCalibration#Y},
	 * {@link AxisCalibration#Z}, {@link AxisCalibration#C} or
	 * {@link AxisCalibration#T}), or {@code -1} if that axis is not present.
	 * <p>
	 * The axis is located <em>by name</em> rather than by a fixed position: axes
	 * may be absent, so an axis' index shifts with the set of axes actually
	 * present (in F-order, {@code c} is at index 2 in {@code xyct} but at index 3
	 * in {@code xyzc}). The lookup goes through {@link #axes(int)}, which is
	 * aligned 1:1 with the dimensions of {@code asImg( 0 )}.
	 *
	 * @param axisName the OME-Zarr axis name
	 * @return the dimension index, or {@code -1}
	 */
	public int axisIndex( final String axisName )
	{
		final AxisCalibration[] axes = axesPerLevel[ 0 ];
		for ( int d = 0; d < axes.length; d++ )
			if ( axisName.equals( axes[ d ].name ) )
				return d;
		return -1;
	}

	/**
	 * Whether the axis with the given OME-Zarr name ({@link AxisCalibration#X},
	 * {@link AxisCalibration#Y}, {@link AxisCalibration#Z},
	 * {@link AxisCalibration#C} or {@link AxisCalibration#T}) is present, i.e.
	 * {@code axisIndex( axisName ) >= 0}.
	 *
	 * @param axisName the OME-Zarr axis name
	 * @return whether the axis is present
	 */
	public boolean hasAxis( final String axisName )
	{
		return axisIndex( axisName ) >= 0;
	}

	/**
	 * Extent of the full-resolution image along the axis with the given OME-Zarr
	 * name, or {@code 1} if no such axis is present. Shorthand for
	 * {@code sizeAlongAxis( axisName, 0 )}.
	 *
	 * @param axisName the OME-Zarr axis name
	 * @return the extent along that axis
	 */
	public long sizeAlongAxis( final String axisName )
	{
		return sizeAlongAxis( axisName, 0 );
	}

	/**
	 * Extent of the image at the given resolution level along the axis with the
	 * given OME-Zarr name, or {@code 1} if no such axis is present.
	 * <p>
	 * The axis is located by name via {@link #axisIndex}, so callers never depend
	 * on a fixed dimension position. The width of a level, for instance, is
	 * {@code sizeAlongAxis( AxisCalibration.X, level )}.
	 *
	 * @param axisName the OME-Zarr axis name
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the extent along that axis
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public long sizeAlongAxis( final String axisName, final int resolutionLevel )
	{
		final int index = axisIndex( axisName );
		final Img< T > img = asImg( resolutionLevel );
		return index < 0 ? 1 : img.dimension( index );
	}

	/**
	 * Number of pixels (voxels) of the image at the given resolution level, over
	 * all axes. See {@link ImageSizes#numPixels}.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the number of pixels
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public long numPixels( final int resolutionLevel )
	{
		return ImageSizes.numPixels( sizeAlongAxis( AxisCalibration.X, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.Y, resolutionLevel ), sizeAlongAxis( AxisCalibration.Z, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.C, resolutionLevel ), sizeAlongAxis( AxisCalibration.T, resolutionLevel ) );
	}

	/**
	 * Number of pixels of a single XY plane (one z, one channel, one timepoint) of
	 * the image at the given resolution level. See {@link ImageSizes#numPixels}.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the number of pixels of one XY plane
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public long numXYSlicePixels( final int resolutionLevel )
	{
		return ImageSizes.numPixels( sizeAlongAxis( AxisCalibration.X, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.Y, resolutionLevel ), 1, 1, 1 );
	}

	/**
	 * Uncompressed size in bytes of the image at the given resolution level, over
	 * all axes. See {@link ImageSizes#uncompressedBytes}.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the size in bytes
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public long uncompressedBytes( final int resolutionLevel )
	{
		return ImageSizes.uncompressedBytes( sizeAlongAxis( AxisCalibration.X, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.Y, resolutionLevel ), sizeAlongAxis( AxisCalibration.Z, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.C, resolutionLevel ), sizeAlongAxis( AxisCalibration.T, resolutionLevel ),
				type );
	}

	/**
	 * Uncompressed size in bytes of a single XY plane (one z, one channel, one
	 * timepoint) of the image at the given resolution level. See
	 * {@link ImageSizes#uncompressedBytes}.
	 *
	 * @param resolutionLevel the level, {@code 0} for the highest resolution
	 * @return the size in bytes of one XY plane
	 * @throws IndexOutOfBoundsException if {@code resolutionLevel} is not in
	 *   {@code [0, numResolutionLevels())}
	 */
	public long uncompressedXYSliceBytes( final int resolutionLevel )
	{
		return ImageSizes.uncompressedBytes( sizeAlongAxis( AxisCalibration.X, resolutionLevel ),
				sizeAlongAxis( AxisCalibration.Y, resolutionLevel ), 1, 1, 1, type );
	}

	/**
	 * Returns the index of the highest-resolution level that is still no wider
	 * than {@code preferredMaxWidth}, or {@code 0} when {@code preferredMaxWidth}
	 * is {@code null}.
	 * <p>
	 * When no level is narrow enough — including the trivial case of a single-level
	 * pyramid that is already too wide — {@link #NO_MATCHING_LEVEL} is returned. It
	 * is up to the caller to decide what to do then: offer
	 * {@link #asSmallestImg()} as the closest available match, ask the user, or
	 * open nothing at all.
	 *
	 * @param preferredMaxWidth the widest acceptable level, or {@code null} for the highest resolution
	 * @return the level index, or {@link #NO_MATCHING_LEVEL}
	 */
	public int suggestResolutionLevel( final Integer preferredMaxWidth )
	{
		if ( preferredMaxWidth == null )
			return 0;
		for ( int level = 0; level < cachedCellImgs.length; level++ )
		{
			if ( sizeAlongAxis( AxisCalibration.X, level ) <= preferredMaxWidth )
				return level;
		}
		return NO_MATCHING_LEVEL;
	}

	@Override
	public String toString()
	{
		final StringBuilder sb = new StringBuilder();
		appendHeader( sb );
		for ( int level = 0; level < numResolutionLevels(); level++ )
			appendLevel( sb, level );
		return sb.toString();
	}

	/**
	 * What holds for the whole pyramid: name, pixel type, level count, which
	 * optional metadata is present and the axis order.
	 */
	private void appendHeader( final StringBuilder sb )
	{
		sb.append( "PyramidContents \"" ).append( name ).append( "\"" )
				.append( " (" ).append( type.getClass().getSimpleName() ).append( ")" )
				.append( ", " ).append( numResolutionLevels() ).append( " resolution level" )
				.append( numResolutionLevels() == 1 ? "" : "s" );
		if ( hasPlaceholderCalibration )
			sb.append( " [placeholder calibration]" );
		if ( omero != null )
			sb.append( " [OMERO metadata present]" );
		if ( labelMetadata != null )
			sb.append( " [image-label metadata present]" );
		if ( !labelImageNames.isEmpty() )
			sb.append( " [label images: " ).append( String.join( ", ", labelImageNames ) ).append( "]" );
		sb.append( "\n" );

		sb.append( "  internal axes order: " );
		for ( AxisCalibration axes : axesPerLevel[ 0 ] )
		{
			sb.append( axes.name ).append( ", " );
		}
		sb.append( "\n" );
	}

	/** Size and calibration of each axis at {@code level}, followed by its transform. */
	private void appendLevel( final StringBuilder sb, final int level )
	{
		final Img< T > img = asImg( level );
		final AxisCalibration[] axes = axesPerLevel[ level ];
		sb.append( "  level " ).append( level ).append( ": " );
		for ( int d = 0; d < axes.length; d++ )
		{
			if ( d > 0 )
				sb.append( "  " );
			sb.append( axes[ d ].name ).append( "=" ).append( img.dimension( d ) );
			if ( !axes[ d ].unit.isEmpty() )
				sb.append( " [" ).append( axes[ d ].scale ).append( " " ).append( axes[ d ].unit ).append( "]" );
			else
				sb.append( " [scale=" ).append( axes[ d ].scale ).append( "]" );
		}
		sb.append( "\n           " );
		sb.append( transforms[ level ] ).append( "\n" );
	}

	public static < T extends NativeType< T > & RealType< T > > Builder< T > builder()
	{
		return new Builder<>();
	}

	/**
	 * Convenience factory for a single-resolution-level pyramid: a
	 * {@link PyramidContents} with exactly one level. Wraps the one image,
	 * transform and axis list into the length-1 arrays the builder expects.
	 * Used by {@link PyramidBackend} implementations when reading a bare array
	 * node (a single resolution level) rather than a whole multiscale image.
	 *
	 * @param <T> pixel type
	 * @param name dataset name
	 * @param type pixel type instance
	 * @param transform level-to-world transform for the single level
	 * @param img the single-level cached cell image
	 * @param axes per-axis calibration for the single level, in imglib2 F-order
	 * @param omero OMERO rendering metadata, or {@code null} if unavailable
	 * @return the one-level pyramid
	 */
	public static < T extends NativeType< T > & RealType< T > > PyramidContents< T > singleLevel(
			final String name, final T type, final AffineTransform3D transform,
			final CachedCellImg< T, ? > img, final AxisCalibration[] axes, final Omero omero )
	{
		return PyramidContents.< T >builder()
				.name( name )
				.type( type )
				.transforms( new AffineTransform3D[] { transform } )
				.cachedCellImgs( Cast.unchecked( new CachedCellImg[] { img } ) )
				.axesPerLevel( new AxisCalibration[][] { axes } )
				.omero( omero )
				.build();
	}

	/**
	 * Factory for one case where a level's calibration has to be made up: a bare
	 * array node read from its own axis names alone, with no parent multiscales
	 * group to state a scale or unit. The result has
	 * {@link #hasPlaceholderCalibration()} set.
	 *
	 * @param <T> pixel type
	 * @param name dataset name
	 * @param type pixel type instance
	 * @param img the single-level cached cell image
	 * @param axes per-axis calibration for the single level, in imglib2 F-order
	 * @return the one-level pyramid
	 */
	public static < T extends NativeType< T > & RealType< T > > PyramidContents< T > singleLevelWithPlaceholderCalibration(
			final String name, final T type, final CachedCellImg< T, ? > img, final AxisCalibration[] axes )
	{
		return PyramidContents.< T >builder()
				.name( name )
				.type( type )
				.transforms( new AffineTransform3D[] { new AffineTransform3D() } )
				.cachedCellImgs( Cast.unchecked( new CachedCellImg[] { img } ) )
				.axesPerLevel( new AxisCalibration[][] { axes } )
				.omero( null )
				.hasPlaceholderCalibration( true )
				.build();
	}

	public static final class Builder< T extends NativeType< T > & RealType< T > >
	{
		private String name;

		private T type;

		private AffineTransform3D[] transforms;

		private CachedCellImg< T, ? >[] cachedCellImgs;

		private AxisCalibration[][] axesPerLevel;

		private Omero omero;

		private ImageLabel labelMetadata;

		private boolean hasPlaceholderCalibration;

		public Builder< T > name( final String name )
		{
			this.name = name;
			return this;
		}

		public Builder< T > type( final T t )
		{
			this.type = t;
			return this;
		}

		public Builder< T > transforms( final AffineTransform3D[] t )
		{
			this.transforms = t;
			return this;
		}

		public Builder< T > cachedCellImgs( final CachedCellImg< T, ? >[] i )
		{
			this.cachedCellImgs = i;
			return this;
		}

		public Builder< T > axesPerLevel( final AxisCalibration[][] a )
		{
			this.axesPerLevel = a;
			return this;
		}

		public Builder< T > omero( final Omero o )
		{
			this.omero = o;
			return this;
		}

		public Builder< T > labelMetadata( final ImageLabel l )
		{
			this.labelMetadata = l;
			return this;
		}

		/**
		 * See {@link PyramidContents#hasPlaceholderCalibration()}. Defaults to {@code false}.
		 *
		 * @param h whether the calibration is a placeholder
		 * @return this builder
		 */
		public Builder< T > hasPlaceholderCalibration( final boolean h )
		{
			this.hasPlaceholderCalibration = h;
			return this;
		}

		public PyramidContents< T > build()
		{
			return new PyramidContents<>( this );
		}
	}
}
