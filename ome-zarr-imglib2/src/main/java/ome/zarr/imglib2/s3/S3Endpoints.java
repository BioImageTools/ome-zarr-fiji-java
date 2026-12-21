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

import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import ome.zarr.imglib2.util.ZarrUtils;

/**
 * Tells an {@code http(s):} URL of a private S3 bucket from one of a plain web
 * server.
 * <p>
 * Such a URL can be read using AWS SDK with AWS credentials.
 * <p>
 * Answers are remembered for the session, per location.
 */
public final class S3Endpoints
{
	/** Connect and read timeout of the probe request. */
	private static final int PROBE_TIMEOUT_MILLIS = 5_000;

	/** Whether a location is a private bucket, keyed by {@link #keyOf}. An answer also holds for every location below it. */
	private static final Map< String, Boolean > PRIVATE_BY_LOCATION = new ConcurrentHashMap<>();

	private S3Endpoints()
	{
		// prevent instantiation
	}

	/**
	 * Whether an anonymous request for {@code uri} is refused (i.e. HTTP 403) by an
	 * S3-compatible endpoint, recognized by an {@code x-amz-*} header.<br>
	 * Sends one request, unless the answer for {@code uri} or a location above it is already known.
	 * The answer of that request is remembered for the session, unless the request failed.
	 *
	 * @param uri an {@code http(s):} URL. Any other scheme gives {@code false}
	 * @return {@code true} if {@code uri} belongs to an S3 bucket that requires credentials
	 */
	public static boolean isPrivateBucket( final URI uri )
	{
		if ( !ZarrUtils.isHttp( uri ) )
			return false;
		return knownAnswer( uri ).orElseGet( () -> probeAndRemember( uri ) );
	}

	/**
	 * Whether {@code uri}, or a location above it, is already known to be a private
	 * bucket. Sends no request.
	 */
	public static boolean isKnownPrivateBucket( final URI uri )
	{
		return ZarrUtils.isHttp( uri ) && knownAnswer( uri ).orElse( false );
	}

	/**
	 * Records that {@code uri} is a private bucket, learned from responses the
	 * caller already has, e.g. refused requests with {@link #isS3Response S3 headers}.
	 */
	public static void rememberPrivateBucket( final URI uri )
	{
		PRIVATE_BY_LOCATION.put( keyOf( uri ), true );
	}

	/** Whether {@code connection} was answered by an S3 endpoint, i.e. carries an {@code x-amz-*} header. */
	public static boolean isS3Response( final HttpURLConnection connection )
	{
		for ( final String header : connection.getHeaderFields().keySet() )
			if ( header != null && header.regionMatches( true, 0, "x-amz-", 0, 6 ) )
				return true;
		return false;
	}

	/**
	 * The remembered answer for {@code uri} or a location above it: {@code true} for a private bucket,
	 * {@code false} for none, and empty if nothing is known yet, so that the caller decides whether to probe.
	 */
	private static Optional< Boolean > knownAnswer( final URI uri )
	{
		final String key = keyOf( uri );
		for ( final Map.Entry< String, Boolean > entry : PRIVATE_BY_LOCATION.entrySet() )
			if ( key.equals( entry.getKey() ) || key.startsWith( entry.getKey() + "/" ) )
				return Optional.of( entry.getValue() );
		return Optional.empty();
	}

	private static String keyOf( final URI uri )
	{
		return ZarrUtils.stripTrailingSlash( Objects.requireNonNull( uri ) ).toString();
	}

	/** Probes {@code uri} and remembers the answer. Without an answer it returns {@code false} and remembers nothing. */
	private static boolean probeAndRemember( final URI uri )
	{
		HttpURLConnection connection = null;
		try
		{
			connection = ( HttpURLConnection ) uri.toURL().openConnection();
			connection.setRequestMethod( "HEAD" );
			connection.setConnectTimeout( PROBE_TIMEOUT_MILLIS );
			connection.setReadTimeout( PROBE_TIMEOUT_MILLIS );
			final boolean answer = connection.getResponseCode() == HttpURLConnection.HTTP_FORBIDDEN && isS3Response( connection );
			PRIVATE_BY_LOCATION.put( keyOf( uri ), answer );
			return answer;
		}
		catch ( Exception e )
		{
			return false;
		}
		finally
		{
			if ( connection != null )
				connection.disconnect();
		}
	}
}
