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
	public static final ReadOptions DEFAULT = new ReadOptions( null );

	private final Integer maxCachedCells;

	private ReadOptions( final Integer maxCachedCells )
	{
		this.maxCachedCells = maxCachedCells;
	}

	/**
	 * Without this, every loaded cell stays cached until memory runs low (soft
	 * references, the ImgLib2 default).
	 *
	 * @param maxCachedCells most cells (chunks) kept strongly per resolution level,
	 *   the rest only weakly. {@code 0} keeps none beyond those still in use, for
	 *   callers with a pixel cache of their own.
	 * @return a copy with that cell cache bound
	 * @throws IllegalArgumentException if {@code maxCachedCells} is negative
	 */
	public ReadOptions withMaxCachedCells( final int maxCachedCells )
	{
		if ( maxCachedCells < 0 )
			throw new IllegalArgumentException( "maxCachedCells must not be negative: " + maxCachedCells );
		return new ReadOptions( maxCachedCells );
	}

	/**
	 * @return the cell cache bound, or {@code null} for none, see {@link #withMaxCachedCells(int)}
	 */
	public Integer getMaxCachedCells()
	{
		return maxCachedCells;
	}
}
