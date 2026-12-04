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
package ome.zarr.imglib2;

/**
 * How {@link PyramidBackend#read(java.net.URI, ReadOptions)} reads an image.
 * Immutable.
 */
public final class ReadOptions
{
	/** Read the way {@link PyramidBackend#read(java.net.URI)} does. */
	public static final ReadOptions DEFAULT = new ReadOptions( true );

	private final boolean omeVersionChecked;

	private ReadOptions( final boolean omeVersionChecked )
	{
		this.omeVersionChecked = omeVersionChecked;
	}

	/**
	 * Without this, a backend refuses a dataset whose OME-Zarr version is not among
	 * its {@link PyramidBackend#supportedOmeVersions()}.
	 *
	 * @return a copy that reads whatever OME-Zarr version a dataset declares
	 */
	public ReadOptions withoutOmeVersionCheck()
	{
		return new ReadOptions( false );
	}

	/**
	 * @return whether an unsupported OME-Zarr version is refused, see {@link #withoutOmeVersionCheck()}
	 */
	public boolean isOmeVersionChecked()
	{
		return omeVersionChecked;
	}
}
