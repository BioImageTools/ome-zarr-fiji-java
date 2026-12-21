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
package ome.zarr.imglib2.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.sun.net.httpserver.HttpServer;

import ome.zarr.ZarrTestUtils;
import ome.zarr.imglib2.exceptions.NotZarrException;
import ome.zarr.imglib2.exceptions.ZarrAccessException;

class ZarrUtilsTest
{
	@Test
	void testIsZarrFolder_validZarrFolders() throws URISyntaxException
	{
		String[] examples = {
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr",
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr/0",
				"ome/zarr/testdata/2d_testing/2d_dataset_v5.ome.zarr",
				"ome/zarr/testdata/2d_testing/2d_dataset_v5.ome.zarr/0"
		};

		for ( String example : examples )
		{
			Path path = ZarrTestUtils.resourcePath( example );
			assertTrue( ZarrUtils.isZarr( path.toUri() ) );
		}
	}

	@Test
	void testIsZarrFolder_invalidZarrFolders() throws URISyntaxException
	{
		String[] examples = {
				"ome/zarr/testdata",
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr/0/0",
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr/0/0/0"
		};

		for ( String example : examples )
		{
			Path path = ZarrTestUtils.resourcePath( example );
			assertFalse( ZarrUtils.isZarr( path.toUri() ) );
		}
	}

	@Test
	void detectsLocalZarrFolderViaFileUri() throws URISyntaxException
	{
		final Path path = ZarrTestUtils.resourcePath( "ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr" );
		assertTrue( ZarrUtils.isZarr( path.toUri() ) );
	}

	@Test
	void rejectsNonZarrLocalFolder() throws URISyntaxException
	{
		final Path path = ZarrTestUtils.resourcePath( "ome/zarr/testdata/2d_testing" );
		assertFalse( ZarrUtils.isZarr( path.toUri() ) );
	}

	@Test
	void rejectsNullUri()
	{
		assertFalse( ZarrUtils.isZarr( null ) );
	}

	@Test
	void rejectsUnsupportedScheme()
	{
		assertFalse( ZarrUtils.isZarr( URI.create( "ftp://example.com/foo" ) ) );
	}

	@Test
	void isS3TestsOnlyTheScheme()
	{
		assertTrue( ZarrUtils.isS3( URI.create( "s3://bucket/a.zarr" ) ) );
		assertTrue( ZarrUtils.isS3( URI.create( "S3://bucket/a.zarr" ) ) );
		assertFalse( ZarrUtils.isS3( URI.create( "https://s3.example.org/bucket/a.zarr" ) ) );
		assertFalse( ZarrUtils.isS3( URI.create( "/data/s3/a.zarr" ) ) );
		assertFalse( ZarrUtils.isS3( null ) );
	}

	@Test
	void rejectsMalformedFileUri()
	{
		// jar: URIs throw FileSystemNotFoundException from Paths.get(URI); the
		// dispatcher should catch that rather than propagate.
		assertFalse( ZarrUtils.isZarr( URI.create( "jar:file:/tmp/foo.jar!/bar" ) ) );
	}

	// --- .ozx archives ---

	@Test
	void detectsLocalOzxArchive( @TempDir final Path tempDir ) throws IOException
	{
		final Path archive = Files.createFile( tempDir.resolve( "img.ozx" ) );
		assertTrue( ZarrUtils.isZarr( archive.toUri() ) );
	}

	@Test
	void rejectsMissingOzxArchive( @TempDir final Path tempDir )
	{
		assertFalse( ZarrUtils.isZarr( tempDir.resolve( "img.ozx" ).toUri() ) );
	}

	@Test
	void rejectsOzxArchiveThatIsAFolder( @TempDir final Path tempDir ) throws IOException
	{
		final Path folder = Files.createDirectory( tempDir.resolve( "img.ozx" ) );
		assertFalse( ZarrUtils.isZarr( folder.toUri() ) );
	}

	/** An existing archive says nothing about a path inside it. */
	@Test
	void rejectsPathInsideLocalOzxArchive( @TempDir final Path tempDir ) throws IOException
	{
		final Path archive = Files.createFile( tempDir.resolve( "img.ozx" ) );
		assertFalse( ZarrUtils.isZarr( URI.create( archive.toUri() + "/0" ) ) );
	}

	@ParameterizedTest
	@CsvSource( {
			"file:///data/img.ozx, true",
			"file:///data/img.ozx/, true",
			"file:///data/img.OZX, true",
			"s3://bucket/data/img.ozx, true",
			"https://example.com/img.ozx, true",
			"file:///data/img.ozx/0, false",
			"file:///data/img.ozxy, false",
			"file:///data/img.ome.zarr, false",
			// A bucket is not an archive, however it is named
			"s3://bucket.ozx, false",
			"mailto:someone@example.com, false" } )
	void recognisesOzxArchiveLocations( final String uri, final boolean expected )
	{
		assertEquals( expected, ZarrUtils.isOzxArchive( URI.create( uri ) ) );
	}

	@Test
	void nullIsNotAnOzxArchive()
	{
		assertFalse( ZarrUtils.isOzxArchive( null ) );
	}

	// --- isZarr(URI) — http: URI tests ---

	private HttpServer server;

	private final Set< String > existingPaths = Collections.synchronizedSet( new HashSet<>() );

	private final Set< String > htmlPaths = Collections.synchronizedSet( new HashSet<>() );

	private final Map< String, Integer > statusByPath = new ConcurrentHashMap<>();

	static Stream< String > omeZarrPaths()
	{
		return Stream.of(
				"/dataset/zarr.json",
				"/dataset/.zgroup",
				"/dataset/.zarray",
				"/dataset/.zattrs"
		);
	}

	@BeforeEach
	void startServer() throws IOException
	{
		existingPaths.clear();
		htmlPaths.clear();
		statusByPath.clear();
		server = HttpServer.create( new InetSocketAddress( "127.0.0.1", 0 ), 0 );
		server.createContext( "/", exchange -> {
			final String path = exchange.getRequestURI().getPath();
			final int code = statusByPath.getOrDefault( path, existingPaths.contains( path ) ? 200 : 404 );
			if ( htmlPaths.contains( path ) )
				exchange.getResponseHeaders().set( "Content-Type", "text/html; charset=utf-8" );
			exchange.sendResponseHeaders( code, -1 );
			exchange.close();
		} );
		server.start();
	}

	@AfterEach
	void stopServer()
	{
		if ( server != null )
			server.stop( 0 );
	}

	private URI base()
	{
		return URI.create( "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/dataset" );
	}

	private void exists( final String... paths )
	{
		existingPaths.addAll( Arrays.asList( paths ) );
	}

	@SuppressWarnings( "all" )
	private void existsAsHtml( final String... paths )
	{
		existingPaths.addAll( Arrays.asList( paths ) );
		htmlPaths.addAll( Arrays.asList( paths ) );
	}

	@ParameterizedTest
	@MethodSource( "omeZarrPaths" )
	void detectsZarrRoot( final String path )
	{
		exists( path );
		assertTrue( ZarrUtils.isZarr( base() ) );
	}

	@Test
	void rejectsLocationWithoutMetadataFiles()
	{
		// no exists() call: server returns 404 for everything
		assertFalse( ZarrUtils.isZarr( base() ) );
	}

	@Test
	void rejectsHtmlContentTypeResponse()
	{
		// A server that returns HTTP 200 with text/html for Zarr metadata paths
		// (e.g. a single-page application routing all requests to index.html)
		// must not be identified as a Zarr dataset.
		existsAsHtml( "/dataset/zarr.json", "/dataset/.zgroup", "/dataset/.zarray" );
		assertFalse( ZarrUtils.isZarr( base() ) );
	}

	@Test
	void normalizesTrailingSlashOnBaseUrl()
	{
		exists( "/dataset/zarr.json" );
		final URI withSlash = URI.create( base() + "/" );
		assertTrue( ZarrUtils.isZarr( withSlash ) );
	}

	@ParameterizedTest
	@CsvSource( { "401", "403", "500" } )
	void refusedHttpAccessIsAnAccessProblem( final int status )
	{
		statusByPath.put( "/dataset/zarr.json", status );
		final URI uri = base();
		final ZarrAccessException e = assertThrows( ZarrAccessException.class, () -> ZarrUtils.checkZarr( uri ) );
		assertEquals( status, e.getStatusCode() );
		assertEquals( uri, e.getUri() );
		assertTrue( e.getMessage().contains( "HTTP " + status ), e.getMessage() );
		// names the dataset URL, not the probed metadata file
		assertTrue( e.getMessage().startsWith( "Could not access " + uri + ":\n" ), e.getMessage() );
		assertFalse( e.getMessage().contains( "zarr.json" ), e.getMessage() );
		assertFalse( ZarrUtils.isZarr( uri ) );
	}

	/** S3-style stores refuse a missing zarr.json, which must not hide a Zarr v2 dataset. */
	@Test
	void refusedZarrJsonDoesNotHideZarrV2Metadata()
	{
		statusByPath.put( "/dataset/zarr.json", 403 );
		exists( "/dataset/.zgroup" );
		assertDoesNotThrow( () -> ZarrUtils.checkZarr( base() ) );
	}

	@Test
	void missingHttpLocationIsNotZarr()
	{
		final URI uri = base();
		final NotZarrException e = assertThrows( NotZarrException.class, () -> ZarrUtils.checkZarr( uri ) );
		assertEquals( uri, e.getUri() );
	}

	@Test
	void unreachableServerIsAnAccessProblem() throws IOException
	{
		final int closedPort;
		try (ServerSocket socket = new ServerSocket( 0 ))
		{
			closedPort = socket.getLocalPort();
		}
		final URI uri = URI.create( "http://127.0.0.1:" + closedPort + "/dataset" );
		final ZarrAccessException e = assertThrows( ZarrAccessException.class, () -> ZarrUtils.checkZarr( uri ) );
		assertEquals( -1, e.getStatusCode() );
		assertTrue( e.getMessage().contains( "could not be reached" ), e.getMessage() );
	}

	@Test
	void unreadableLocalFolderIsAnAccessProblem( @TempDir final Path tempDir ) throws IOException
	{
		final Path folder = Files.createDirectory( tempDir.resolve( "img.ome.zarr" ) );
		Files.createFile( folder.resolve( "zarr.json" ) );
		assertDoesNotThrow( () -> ZarrUtils.checkZarr( folder.toUri() ) );
		withPermissions( folder, "---------", () -> {
			final URI uri = folder.toUri();
			final ZarrAccessException e = assertThrows( ZarrAccessException.class, () -> ZarrUtils.checkZarr( uri ) );
			assertTrue( e.getMessage().contains( "Permission denied" ), e.getMessage() );
		} );
	}

	@Test
	void unreadableLocalOzxArchiveIsAnAccessProblem( @TempDir final Path tempDir ) throws IOException
	{
		final Path archive = Files.createFile( tempDir.resolve( "img.ozx" ) );
		assertDoesNotThrow( () -> ZarrUtils.checkZarr( archive.toUri() ) );
		withPermissions( archive, "---------", () -> {
			final URI uri = archive.toUri();
			final ZarrAccessException e = assertThrows( ZarrAccessException.class, () -> ZarrUtils.checkZarr( uri ) );
			assertTrue( e.getMessage().contains( "Permission denied" ), e.getMessage() );
		} );
	}

	/** Looking up known file names needs search (execute) permission only, not listing (read). */
	@Test
	void searchableButUnlistableLocalFolderIsZarr( @TempDir final Path tempDir ) throws IOException
	{
		final Path folder = Files.createDirectory( tempDir.resolve( "img.ome.zarr" ) );
		Files.createFile( folder.resolve( "zarr.json" ) );
		withPermissions( folder, "--x------", () -> assertDoesNotThrow( () -> ZarrUtils.checkZarr( folder.toUri() ) ) );
	}

	@Test
	void missingLocalOzxArchiveIsShownAsPath( @TempDir final Path tempDir )
	{
		final Path archive = tempDir.resolve( "img.ozx" );
		final URI uri = archive.toUri();
		final NotZarrException e = assertThrows( NotZarrException.class, () -> ZarrUtils.checkZarr( uri ) );
		assertTrue( e.getMessage().endsWith( archive.toString() ), e.getMessage() );
		assertFalse( e.getMessage().contains( "file:" ), e.getMessage() );
	}

	@Test
	void missingLocalFolderIsNotZarr( @TempDir final Path tempDir )
	{
		final URI uri = tempDir.resolve( "missing.ome.zarr" ).toUri();
		assertThrows( NotZarrException.class, () -> ZarrUtils.checkZarr( uri ) );
	}

	@Test
	void unprobedSchemeIsAnAccessProblem()
	{
		final URI uri = URI.create( "s3://bucket/img.ome.zarr" );
		final ZarrAccessException e = assertThrows( ZarrAccessException.class, () -> ZarrUtils.checkZarr( uri ) );
		assertTrue( e.getMessage().contains( "'s3'" ), e.getMessage() );
	}

	/**
	 * Runs {@code check} with the POSIX {@code permissions} (e.g. {@code "--x------"})
	 * on {@code path}, restoring the original ones afterwards so that
	 * {@code @TempDir} can clean up. Skipped where permissions cannot take effect:
	 * on a non-POSIX file system, or when running as root, who may read anything.
	 */
	private static void withPermissions( final Path path, final String permissions, final Runnable check ) throws IOException
	{
		assumeTrue( path.getFileSystem().supportedFileAttributeViews().contains( "posix" ) );
		final Set< PosixFilePermission > original = Files.getPosixFilePermissions( path );
		Files.setPosixFilePermissions( path, PosixFilePermissions.fromString( permissions ) );
		try
		{
			assumeFalse( Files.isReadable( path ), "permissions are not enforced, e.g. running as root" );
			check.run();
		}
		finally
		{
			Files.setPosixFilePermissions( path, original );
		}
	}

	@ParameterizedTest
	@CsvSource( {
			// A dropped resolution level, with and without a trailing slash
			"file:///data/img.ome.zarr/0,          file:/data/img.ome.zarr/",
			"file:///data/img.ome.zarr/0/,         file:/data/img.ome.zarr/",
			"file:///data/img.ome.zarr/sub/0,      file:/data/img.ome.zarr/sub/",
			// Percent-encoded segments stay encoded
			"file:///data/my%20img.ome.zarr/0,     file:/data/my%20img.ome.zarr/",
			"https://example.com/img.ome.zarr/0,   https://example.com/img.ome.zarr/",
			"s3://bucket/img.ome.zarr/0,           s3://bucket/img.ome.zarr/",
			// A single path segment has the store root as its parent
			"https://example.com/0,                https://example.com/",
			"s3://bucket/img.ome.zarr,             s3://bucket/",
			// Query and fragment are dropped
			"https://example.com/a/b?x=1,          https://example.com/a/",
			"https://example.com/a/b#f,            https://example.com/a/"
	} )
	void parentUriRemovesLastPathSegment( final String uri, final String expectedParent )
	{
		assertEquals( URI.create( expectedParent ), ZarrUtils.parentUri( URI.create( uri ) ) );
	}

	@ParameterizedTest
	@CsvSource( {
			// Scheme and host are not path segments, so there is nothing to walk up
			// to: these must not yield "https://".
			"https://example.com",
			"https://example.com/",
			"file:///",
			// An opaque URI has no path at all
			"mailto:someone@example.com",
			// A lone relative segment
			"0"
	} )
	void parentUriIsNullWithoutAParentSegment( final String uri )
	{
		assertNull( ZarrUtils.parentUri( URI.create( uri ) ) );
	}

	@Test
	void parentUriOfNullIsNull()
	{
		assertNull( ZarrUtils.parentUri( null ) );
	}

	@ParameterizedTest
	@CsvSource( nullValues = "null", value = {
			// The trailing slash parentUri always adds comes off again
			"file:/data/img.ome.zarr/,   file:/data/img.ome.zarr",
			"s3://bucket/img.ome.zarr/,  s3://bucket/img.ome.zarr",
			// A location without one is returned unchanged
			"file:/data/img.ozx,         file:/data/img.ozx",
			// Only a single slash goes, and only at the very end
			"https://example.com//,      https://example.com/",
			"https://example.com/a/b,    https://example.com/a/b",
			// Never throws on a missing location
			"null,                       null"
	} )
	void stripTrailingSlashRemovesASingleTrailingSlash( final String uri, final String expected )
	{
		final URI stripped = ZarrUtils.stripTrailingSlash( uri == null ? null : URI.create( uri ) );
		assertEquals( expected == null ? null : URI.create( expected ), stripped );
	}

	@ParameterizedTest
	@CsvSource( {
			"file:///data/img.ome.zarr/0,         0",
			"file:///data/img.ome.zarr/0/,        0",
			"s3://bucket/img.ome.zarr/1,          1",
			// Doubled slashes and "." segments do not become segments of their own
			"file:///data/img.ome.zarr//0,        0",
			"file:///data/img.ome.zarr/./0,       0",
			// The segment is decoded, since it is used as a display name
			"file:///data/my%20img.ome.zarr,      my img.ome.zarr",
			// A query or fragment is not part of the name
			"https://example.com/img.zarr/0?x=1,  0",
			"https://example.com/img.zarr/0#f,    0",
			// Without path segments the host or bucket names the location, rather
			// than the host being mistaken for a path segment
			"https://example.com,                 example.com",
			"https://example.com/,                example.com",
			"s3://bucket,                         bucket"
	} )
	void lastSegmentIsTheDecodedFinalPathSegment( final String uri, final String expected )
	{
		assertEquals( expected, ZarrUtils.lastSegment( URI.create( uri ) ) );
	}

	@ParameterizedTest
	@CsvSource( {
			"file:///",
			"mailto:someone@example.com"
	} )
	void lastSegmentIsEmptyWithoutSegmentOrAuthority( final String uri )
	{
		assertEquals( "", ZarrUtils.lastSegment( URI.create( uri ) ) );
	}

	@Test
	void lastSegmentOfNullIsEmpty()
	{
		assertEquals( "", ZarrUtils.lastSegment( null ) );
	}

	@ParameterizedTest
	@CsvSource( {
			"file:///data/img.ome.zarr/0,             0",
			"file:///data/img.ome.zarr/0/,            0",
			"file:///data/img.ome.zarr/1,             1",
			"file:///data/img.ome.zarr//0,            0",
			"file:///data/img.ome.zarr/./0,           0",
			// A multi-segment dataset path
			"file:///data/img.ome.zarr/sub/0,         sub/0",
			// The child location is encoded, the metadata value is plain text
			"file:///data/my%20img.zarr/level%200,    level 0",
			// A query or fragment does not hide the segment
			"https://example.com/img.zarr/0?x=1,      0",
			// A dataset path is relative per the spec, but a stray leading slash
			// still identifies the same segment
			"file:///data/img.ome.zarr/0,             /0"
	} )
	void isChildPathMatchesWholeTrailingSegments( final String childUri, final String datasetPath )
	{
		assertTrue( ZarrUtils.isChildPath( URI.create( childUri ), datasetPath ) );
	}

	@ParameterizedTest
	@CsvSource( {
			// A different level
			"file:///data/img.ome.zarr/1,             0",
			// Whole segments only: "0" is not the tail of the segment "x0"
			"file:///data/img.ome.zarr/x0,            0",
			// The dataset path must match at a segment boundary
			"file:///data/img.ome.zarr/nosub/0,       sub/0",
			// A dataset path longer than the child's path cannot identify it
			"file:///data/0,                          img.ome.zarr/0",
			// The host is not a path segment
			"https://example.com,                     example.com",
			// Nothing to compare against
			"file:///data/img.ome.zarr/0,             ''"
	} )
	void isChildPathRejectingNonMatchingPaths( final String childUri, final String datasetPath )
	{
		assertFalse( ZarrUtils.isChildPath( URI.create( childUri ), datasetPath ) );
	}

	@Test
	void isChildPathRejectingNullArguments()
	{
		assertFalse( ZarrUtils.isChildPath( null, "0" ) );
		assertFalse( ZarrUtils.isChildPath( URI.create( "file:///data/img.ome.zarr/0" ), null ) );
	}
}
