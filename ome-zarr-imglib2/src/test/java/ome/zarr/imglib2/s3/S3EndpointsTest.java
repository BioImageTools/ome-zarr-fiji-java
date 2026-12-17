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
package ome.zarr.imglib2.s3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * Runs {@link S3Endpoints} against a local server that answers like a private
 * bucket ({@code /private}), a public bucket ({@code /public}, 404 with S3
 * headers) or a plain web server ({@code /web}, 403 without them).
 * <p>
 * Answers are remembered for the whole JVM, so every URL here is on this
 * server's own random port.
 */
class S3EndpointsTest
{
	private HttpServer server;

	private final List< String > requests = new CopyOnWriteArrayList<>();

	@BeforeEach
	void startServer() throws Exception
	{
		server = HttpServer.create( new InetSocketAddress( "127.0.0.1", 0 ), 0 );
		server.createContext( "/", exchange -> {
			final String path = exchange.getRequestURI().getPath();
			requests.add( exchange.getRequestMethod() + " " + path );
			if ( !path.startsWith( "/web" ) )
				exchange.getResponseHeaders().add( "x-amz-request-id", "test" );
			exchange.sendResponseHeaders( path.startsWith( "/public" ) ? 404 : 403, -1 );
			exchange.close();
		} );
		server.start();
	}

	@AfterEach
	void stopServer()
	{
		server.stop( 0 );
	}

	@Test
	void probesOnceAndRemembersPerLocation()
	{
		assertTrue( S3Endpoints.isPrivateBucket( url( "/private/a.zarr" ) ) );
		assertEquals( Collections.singletonList( "HEAD /private/a.zarr" ), requests );

		// Known now: the same location, with a trailing slash, and every location below it cost no request.
		assertTrue( S3Endpoints.isPrivateBucket( url( "/private/a.zarr/" ) ) );
		assertTrue( S3Endpoints.isKnownPrivateBucket( url( "/private/a.zarr/labels/cells" ) ) );
		assertEquals( 1, requests.size() );

		// A location beside it, or one that merely shares its name as a prefix, is probed on its own.
		assertFalse( S3Endpoints.isKnownPrivateBucket( url( "/private/b.zarr" ) ) );
		assertFalse( S3Endpoints.isKnownPrivateBucket( url( "/private/a.zarr_v2" ) ) );
		assertEquals( 1, requests.size() );
		assertTrue( S3Endpoints.isPrivateBucket( url( "/private/b.zarr" ) ) );
		assertEquals( 2, requests.size() );

		// A public bucket and a plain web server are not private, and that answer is remembered too.
		assertFalse( S3Endpoints.isPrivateBucket( url( "/public/c.zarr" ) ) );
		assertFalse( S3Endpoints.isPrivateBucket( url( "/web/d.zarr" ) ) );
		assertFalse( S3Endpoints.isPrivateBucket( url( "/web/d.zarr" ) ) );
		assertEquals( 4, requests.size() );

		// Told by a caller that already saw the refusals, without any request.
		S3Endpoints.rememberPrivateBucket( url( "/web/e.zarr/" ) );
		assertTrue( S3Endpoints.isKnownPrivateBucket( url( "/web/e.zarr" ) ) );
		assertTrue( S3Endpoints.isKnownPrivateBucket( url( "/web/e.zarr/0" ) ) );
		assertEquals( 4, requests.size() );

		// Other schemes are never private buckets.
		assertFalse( S3Endpoints.isPrivateBucket( URI.create( "s3://bucket/f.zarr" ) ) );
		assertFalse( S3Endpoints.isPrivateBucket( URI.create( "file:/tmp/f.zarr" ) ) );
		assertEquals( 4, requests.size() );
	}

	private URI url( final String path )
	{
		return URI.create( "http://127.0.0.1:" + server.getAddress().getPort() + path );
	}
}
