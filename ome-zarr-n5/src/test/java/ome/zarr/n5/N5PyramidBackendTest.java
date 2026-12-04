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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;

import org.junit.jupiter.api.Test;
import org.scijava.Context;

import ome.zarr.imglib2.PyramidBackend;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.imglib2.util.ZarrUtils;
import ome.zarr.imglib2.exceptions.ZipArchiveUnsupportedException;
import ome.zarr.imglib2.PyramidBackendTestBase;
import ome.zarr.ZarrTestUtils;

class N5PyramidBackendTest implements PyramidBackendTestBase
{
	public PyramidContents< ? > read( final String resource, final Context context )
			throws URISyntaxException
	{
		Path path = ZarrTestUtils.resourcePath( resource );
		return new N5PyramidBackend().read( path.toUri() );
	}

	@Override
	public PyramidBackend backend()
	{
		return new N5PyramidBackend();
	}

	@Test
	void declaresItsNameAndSupportedOmeVersions()
	{
		final N5PyramidBackend backend = new N5PyramidBackend();
		assertEquals( "N5", backend.getName() );
		assertEquals( new HashSet<>( Arrays.asList( "0.3", "0.4", "0.5" ) ), backend.supportedOmeVersions() );
	}

	@Test
	void testStaticReadPyramid() throws URISyntaxException
	{
		Path path = ZarrTestUtils.resourcePath( "ome/zarr/testdata/5d_testing/5d_dataset_v4.ome.zarr" );
		PyramidContents< ? > contents = N5PyramidBackend.readPyramid( path.toUri() );
		assertNotNull( contents );
		assertEquals( ZarrTestUtils.IMAGE_NAME, contents.name() );
		assertEquals( 5, contents.numDimensions() );
		assertEquals( 2, contents.numResolutionLevels() );
	}

	/**
	 * The archive is refused up front, naming the backend, without touching the
	 * file – so a non-existent one is refused just the same.
	 */
	@Test
	void zippedArchiveIsRefusedWithATellingMessage()
	{
		final URI archive = URI.create( "file:/no/such/image.ozx" );
		final ZipArchiveUnsupportedException e = assertThrows( ZipArchiveUnsupportedException.class,
				() -> N5PyramidBackend.readPyramid( archive ) );
		assertEquals( "N5", e.getBackendName() );
		assertTrue( e.getMessage().contains( "zipped" ), e.getMessage() );
	}

	/** A path inside an archive is not an archive location and gets no special treatment. */
	@Test
	void pathInsideZippedArchiveIsNotTreatedAsAnArchive()
	{
		final URI inside = URI.create( "file:/no/such/image.ozx/0" );
		assertFalse( ZarrUtils.isOzxArchive( inside ) );
		// It still fails – the path does not exist – just not as an archive.
		final RuntimeException e = assertThrows( RuntimeException.class,
				() -> N5PyramidBackend.readPyramid( inside ) );
		assertFalse( e instanceof ZipArchiveUnsupportedException, "Unexpected archive verdict: " + e );
	}
}
