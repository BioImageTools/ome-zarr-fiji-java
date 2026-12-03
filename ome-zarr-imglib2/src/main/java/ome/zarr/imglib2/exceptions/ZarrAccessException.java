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
package ome.zarr.imglib2.exceptions;

import java.net.URI;

/**
 * Thrown by {@link ome.zarr.imglib2.util.ZarrUtils#checkZarr(URI)} when a
 * location could not be looked into, so whether it is Zarr is unknown: no
 * permission, an HTTP status other than 2xx or 404, an unreachable server, or a
 * scheme that cannot be checked.
 * <p>
 * The message is a user-facing sentence that names the location.
 */
public class ZarrAccessException extends RuntimeException
{
	private final URI uri;

	private final int statusCode;

	/**
	 * @param uri the location that could not be looked into
	 * @param statusCode the HTTP status, or {@code -1} if there was no HTTP answer
	 * @param message user-facing sentence naming the location and the reason
	 * @param cause the underlying error, or {@code null}
	 */
	public ZarrAccessException( final URI uri, final int statusCode, final String message, final Throwable cause )
	{
		super( message, cause );
		this.uri = uri;
		this.statusCode = statusCode;
	}

	/**
	 * @return the location that could not be looked into
	 */
	public URI getUri()
	{
		return uri;
	}

	/**
	 * @return the HTTP status, or {@code -1} if there was no HTTP answer
	 */
	public int getStatusCode()
	{
		return statusCode;
	}
}
