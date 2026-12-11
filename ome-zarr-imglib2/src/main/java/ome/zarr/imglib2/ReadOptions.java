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


import java.util.Objects;

/**
 * How {@link PyramidBackend#read(java.net.URI, ReadOptions)} reads an image.
 * Immutable to callers: each {@code with...} method returns a changed copy.
 */
public final class ReadOptions
{
	private CellCacheConfig cellCacheConfig = CellCacheConfig.softRef();

	private boolean anyOmeVersionAccepted;

	/** Reads the way {@link PyramidBackend#read(java.net.URI)} does. */
	public ReadOptions()
	{
	}

	/** A copy of {@code other} for the {@code with...} methods to change one option of. */
	private ReadOptions( final ReadOptions other )
	{
		cellCacheConfig = other.cellCacheConfig;
		anyOmeVersionAccepted = other.anyOmeVersionAccepted;
	}

	/**
	 * Without this, {@link CellCacheConfig#softRef()}.
	 *
	 * @param cellCacheConfig which cache keeps the loaded cells of each resolution level
	 * @return a copy that reads with that cell cache
	 */
	public ReadOptions withCellCacheConfig( final CellCacheConfig cellCacheConfig )
	{
		final ReadOptions copy = new ReadOptions( this );
		copy.cellCacheConfig = Objects.requireNonNull( cellCacheConfig );
		return copy;
	}

	/**
	 * @return which cell cache is used, never {@code null}, see {@link #withCellCacheConfig(CellCacheConfig)}
	 */
	public CellCacheConfig getCellCacheConfig()
	{
		return cellCacheConfig;
	}

	/**
	 * Without this, a backend refuses a dataset whose OME-Zarr version is not among
	 * its {@link PyramidBackend#supportedOmeVersions()}.
	 *
	 * @return a copy that reads whatever OME-Zarr version a dataset declares
	 */
	public ReadOptions withAnyOmeVersionAccepted()
	{
		final ReadOptions copy = new ReadOptions( this );
		copy.anyOmeVersionAccepted = true;
		return copy;
	}

	/**
	 * @return whether a dataset is read whatever OME-Zarr version it declares, see {@link #withAnyOmeVersionAccepted()}
	 */
	public boolean acceptsAnyOmeVersion()
	{
		return anyOmeVersionAccepted;
	}
}
