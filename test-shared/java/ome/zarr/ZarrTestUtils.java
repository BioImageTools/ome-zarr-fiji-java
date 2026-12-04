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
package ome.zarr;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ZarrTestUtils
{
	public static final String IMAGE_NAME = "image";

	public static Path resourcePath( final String resource ) throws URISyntaxException
	{
		URL url = ZarrTestUtils.class.getClassLoader().getResource( resource );
		assertNotNull( url, "Resource folder not found: " + resource );
		return Paths.get( url.toURI() );
	}

	/**
	 * Zips an example dataset into {@code archive}, with entries relative to the
	 * dataset root, so the archive holds the dataset itself.
	 *
	 * @param resource resource path of the dataset folder to zip
	 * @param archive the archive file to write, e.g. a file in a {@code @TempDir}
	 * @return {@code archive}, for chaining
	 */
	public static Path zipDataset( final String resource, final Path archive )
			throws URISyntaxException, IOException
	{
		final Path root = resourcePath( resource );
		try (OutputStream out = Files.newOutputStream( archive );
				ZipOutputStream zip = new ZipOutputStream( out );
				Stream< Path > files = Files.walk( root ))
		{
			for ( final Path file : ( Iterable< Path > ) files.filter( Files::isRegularFile )::iterator )
			{
				zip.putNextEntry( new ZipEntry( root.relativize( file ).toString().replace( '\\', '/' ) ) );
				Files.copy( file, zip );
				zip.closeEntry();
			}
		}
		return archive;
	}

	/**
	 * Copies an OME-Zarr v0.5 example dataset to {@code target} and makes its
	 * {@code zarr.json} declare {@code omeVersion} instead, the metadata left as it is.
	 *
	 * @param resource resource path of a v0.5 dataset folder
	 * @param target the folder to copy to, e.g. one in a {@code @TempDir}
	 * @param omeVersion the OME-Zarr version the copy declares
	 * @return {@code target}, for chaining
	 */
	public static Path copyDatasetDeclaringOmeVersion( final String resource, final Path target, final String omeVersion )
			throws URISyntaxException, IOException
	{
		final Path root = resourcePath( resource );
		try (Stream< Path > files = Files.walk( root ))
		{
			for ( final Path file : ( Iterable< Path > ) files::iterator )
			{
				final Path copy = target.resolve( root.relativize( file ).toString() );
				if ( Files.isDirectory( file ) )
					Files.createDirectories( copy );
				else
					Files.copy( file, copy );
			}
		}
		final Path zarrJson = target.resolve( "zarr.json" );
		final String metadata = new String( Files.readAllBytes( zarrJson ), StandardCharsets.UTF_8 );
		final String relabelled = metadata.replace( "\"version\": \"0.5\"", "\"version\": \"" + omeVersion + "\"" );
		assertNotEquals( metadata, relabelled, "No \"version\": \"0.5\" in " + zarrJson );
		Files.write( zarrJson, relabelled.getBytes( StandardCharsets.UTF_8 ) );
		return target;
	}

	/**
	 * The multiscale example datasets, covering 2d to 5d in every axis order, each
	 * in OME-Zarr v0.4 (Zarr v2) and v0.5 (Zarr v3). Suitable as a JUnit
	 * {@code @MethodSource}.
	 */
	public static Stream< String > omeZarrExamples()
	{
		return Stream.of(
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/2d_testing/2d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyc/3d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyc/3d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyt/3d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyt/3d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyz/3d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/3d_testing/xyz/3d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyct/4d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyct/4d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyzc/4d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyzc/4d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyzt/4d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/4d_testing/xyzt/4d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/5d_testing/5d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/5d_testing/5d_dataset_v5.ome.zarr"
		);
	}
}
