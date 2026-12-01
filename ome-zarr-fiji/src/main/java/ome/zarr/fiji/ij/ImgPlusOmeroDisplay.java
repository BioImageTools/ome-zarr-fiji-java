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
package ome.zarr.fiji.ij;

import java.awt.Color;
import java.util.List;

import net.imagej.ImgPlus;
import net.imagej.axis.Axes;
import net.imglib2.display.ColorTable8;

import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.metadata.Omero;

/**
 * Applies the OMERO channel settings to an {@link ImgPlus} for ImageJ: display ranges and colors.
 * The ImageJ counterpart of {@link ome.zarr.fiji.bdv.BdvOmeroDisplay}.
 */
public final class ImgPlusOmeroDisplay
{
	private ImgPlusOmeroDisplay()
	{}

	/**
	 * Gives each channel of {@code imgPlus} the display range and color its OMERO channel metadata asks for.
	 *
	 * @param imgPlus the image to set them on, with a channel axis in channel order
	 * @param channels the OMERO channels to apply, one per channel and in channel order, as
	 *   returned by {@link PyramidContents#omeroChannels()}
	 */
	public static void apply( final ImgPlus< ? > imgPlus, final List< Omero.Channel > channels )
	{
		setDisplayRanges( imgPlus, channels );
		setColorTables( imgPlus, channels );
	}

	/**
	 * Gives each channel the display range of its OMERO window. ImageJ only computes
	 * one (auto-contrast) for a channel without it, and ImageJ 1 takes it over too.
	 * A window without a range, e.g. one whose {@code start}/{@code end} are missing,
	 * is skipped.
	 *
	 * @param channels as returned by {@link PyramidContents#omeroChannels()}
	 */
	private static void setDisplayRanges( final ImgPlus< ? > imgPlus, final List< Omero.Channel > channels )
	{
		for ( int c = 0; c < channels.size(); c++ )
		{
			final Omero.Channel.Window window = channels.get( c ) == null ? null : channels.get( c ).window();
			if ( window != null && window.end() > window.start() )
			{
				imgPlus.setChannelMinimum( c, window.start() );
				imgPlus.setChannelMaximum( c, window.end() );
			}
		}
	}

	/**
	 * Colors each channel with a lookup table from black to its OMERO color.
	 * A channel without a color, or with one that is not an {@code RRGGBB} hex string,
	 * keeps ImageJ's default.
	 *
	 * @param channels as returned by {@link PyramidContents#omeroChannels()}
	 */
	private static void setColorTables( final ImgPlus< ? > imgPlus, final List< Omero.Channel > channels )
	{
		if ( channels.isEmpty() )
			return;
		// ImageJ reads the table of a channel at the index of the channel's first plane.
		int planesPerChannel = 1;
		for ( int d = 2; d < imgPlus.dimensionIndex( Axes.CHANNEL ); d++ )
			planesPerChannel *= ( int ) imgPlus.dimension( d );
		imgPlus.initializeColorTables( ( channels.size() - 1 ) * planesPerChannel + 1 );
		for ( int channelIndex = 0; channelIndex < channels.size(); channelIndex++ )
		{
			final Color color = channels.get( channelIndex ) == null ? null : channels.get( channelIndex ).awtColor();
			if ( color != null )
				imgPlus.setColorTable( colorTable( color ), channelIndex * planesPerChannel );
		}
	}

	/** A lookup table from black to {@code color}. */
	private static ColorTable8 colorTable( final Color color )
	{
		final byte[][] values = new byte[ 3 ][ 256 ];
		for ( int i = 0; i < 256; i++ )
		{
			values[ 0 ][ i ] = ( byte ) ( color.getRed() * i / 255 );
			values[ 1 ][ i ] = ( byte ) ( color.getGreen() * i / 255 );
			values[ 2 ][ i ] = ( byte ) ( color.getBlue() * i / 255 );
		}
		return new ColorTable8( values );
	}
}
