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
package ome.zarr.fiji.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.scijava.Context;

import bdv.util.BdvHandle;
import ome.zarr.ZarrTestUtils;
import ome.zarr.fiji.Pyramidal;
import ome.zarr.fiji.bdv.PyramidalBdv;
import ome.zarr.fiji.plugins.PyramidalService;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.n5.N5PyramidBackend;

class BdvUtilsTest
{
	private static final String SPOTS = "ome/zarr/testdata/bdv_testing/logo_spots.ome.zarr";

	private static final String LABELS = "ome/zarr/testdata/bdv_testing/logo_labels.ome.zarr";

	/** {@code show} runs on the EDT, and an exception thrown there reaches the calling thread unwrapped. */
	@Test
	void showRethrowsExceptionFromEdt()
	{
		assertTrue( !SwingUtilities.isEventDispatchThread() );
		assertThrows( NullPointerException.class, () -> BdvUtils.show( null, null ) );
	}

	/** Two OME-Zarrs end up in one BDV window, as one pyramidal each. */
	@Test
	void showInOneWindowShowsAllInOneWindow() throws Exception
	{
		PyramidContents< ? > spots = N5PyramidBackend.readPyramid( ZarrTestUtils.resourcePath( SPOTS ).toUri() );
		PyramidContents< ? > labels = N5PyramidBackend.readPyramid( ZarrTestUtils.resourcePath( LABELS ).toUri() );
		try (Context context = new Context())
		{
			PyramidalService pyramidalService = context.getService( PyramidalService.class );
			BdvHandle bdvHandle = BdvUtils.showInOneWindow( Arrays.asList( spots, labels ), context );
			try
			{
				assertEquals( 2, bdvHandle.getViewerPanel().state().getSources().size() );
				assertEquals( 2, pyramidalService.getPyramidals().size() );
				for ( Pyramidal pyramidal : pyramidalService.getPyramidals() )
					assertTrue( bdvHandle.getViewerPanel().state().getSources().containsAll( ( ( PyramidalBdv< ? > ) pyramidal ).asSources() ) );
			}
			finally
			{
				bdvHandle.close();
				SwingUtilities.invokeAndWait( () -> {} );
			}
		}
	}

	@Test
	void showInOneWindowOpensNoWindowForNothing()
	{
		assertNull( BdvUtils.showInOneWindow( Collections.emptyList(), null ) );
	}
}
