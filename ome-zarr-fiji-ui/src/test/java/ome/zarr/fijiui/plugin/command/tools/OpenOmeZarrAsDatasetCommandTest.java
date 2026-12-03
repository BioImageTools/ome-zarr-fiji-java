/*-
 * #%L
 * OME-Zarr integration into FIJI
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
package ome.zarr.fijiui.plugin.command.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.scijava.Context;
import org.scijava.prefs.PrefService;

import ome.zarr.ZarrTestUtils;
import ome.zarr.fiji.ij.PyramidalDataset;
import ome.zarr.fijiui.open.options.OmeZarrOpeningSettings;

class OpenOmeZarrAsDatasetCommandTest
{
	/**
	 * Scripts get the full resolution whatever preferred width is configured, and an
	 * OME-Zarr version the backend does not support is reported as an error instead of
	 * asked about, as a question would block a macro.
	 */
	@Test
	void readsTheFullResolutionAndReportsAnUnsupportedVersionWithoutAsking( @TempDir final Path tempDir ) throws Exception
	{
		try (Context context = new Context())
		{
			final PrefService prefs = context.getService( PrefService.class );
			prefs.clearAll();
			// Would pick level 1 (32 px wide) of the 64 px wide image in ImageJ.
			new OmeZarrOpeningSettings( null, 40 ).saveSettingsToPreferences( prefs );
			final List< String > errors = new ArrayList<>();

			final String image = ZarrTestUtils.resourcePath( "ome/zarr/testdata/5d_testing/5d_dataset_v5.ome.zarr" ).toString();
			final PyramidalDataset dataset = OpenOmeZarrAsDatasetCommand.read( image, context, errors::add );
			assertEquals( 0, dataset.resolutionLevel() );
			assertEquals( Collections.emptyList(), errors );

			final Path v07 = ZarrTestUtils.copyDatasetDeclaringOmeVersion(
					"ome/zarr/testdata/pyramid_testing/pyramid_v5.zarr", tempDir.resolve( "v07.zarr" ), "0.7" );
			assertNull( OpenOmeZarrAsDatasetCommand.read( v07.toString(), context, errors::add ) );
			assertEquals( 1, errors.size() );
			assertTrue( errors.get( 0 ).contains( "OME-Zarr 0.7" ) && errors.get( 0 ).endsWith( "It was not opened." ),
					errors.get( 0 ) );

			prefs.clearAll();
		}
	}
}
