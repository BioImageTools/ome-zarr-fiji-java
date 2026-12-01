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
package ome.zarr.fiji.bdv;

import java.lang.invoke.MethodHandles;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import bdv.viewer.ConverterSetups;
import bdv.viewer.SourceAndConverter;
import bdv.viewer.ViewerState;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.metadata.Omero;

/**
 * @deprecated Will be removed with the 0.12 release. Use {@link BdvOmeroDisplay}, to which this class forwards.
 */
@Deprecated
public final class OmeroDisplay
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	private OmeroDisplay()
	{
		// prevent instantiation of this class
	}

	/**
	 * The OMERO channel metadata to apply to display sources. One entry per source and in source order.
	 * <p>
	 * Returns an empty list when there is nothing to apply, i.e., no OMERO metadata at
	 * all, or a channel count that disagrees with the number of sources. Callers must therefore test
	 * {@link List#isEmpty()}, not for {@code null}.
	 *
	 * @param omero the dataset's OMERO metadata, may be {@code null}
	 * @param numChannels the number of display sources to be configured
	 * @return the channels to apply, empty if they cannot be applied
	 * @deprecated Will be removed with the 0.12 release. Use {@link PyramidContents#omeroChannels()}.
	 */
	@Deprecated
	public static List< Omero.Channel > channels( final Omero omero, final int numChannels )
	{
		if ( omero == null || omero.channels() == null || omero.channels().isEmpty() )
			return Collections.emptyList();
		if ( omero.channels().size() != numChannels )
		{
			logger.warn(
					"The number of channels in the Omero metadata ({}) does not match the number of sources in the dataset ({}). Channel properties will not be applied.",
					omero.channels().size(), numChannels );
			return Collections.emptyList();
		}
		return omero.channels();
	}

	/**
	 * @deprecated Will be removed with the 0.12 release. Use
	 *   {@link BdvOmeroDisplay#apply(List, List, ConverterSetups, ViewerState)}.
	 */
	@Deprecated
	public static void apply( final List< Omero.Channel > omeroChannels,
			final List< ? extends SourceAndConverter< ? > > sources,
			final ConverterSetups converterSetups, final ViewerState state )
	{
		BdvOmeroDisplay.apply( omeroChannels, sources, converterSetups, state );
	}

	/**
	 * @deprecated Will be removed with the 0.12 release. Use {@link BdvOmeroDisplay#setTimepoint(Omero, ViewerState)}.
	 */
	@Deprecated
	public static void setTimepoint( final Omero omero, final ViewerState state )
	{
		BdvOmeroDisplay.setTimepoint( omero, state );
	}
}
