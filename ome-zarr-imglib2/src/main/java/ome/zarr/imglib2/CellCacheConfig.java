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

import net.imglib2.cache.LoaderCache;
import net.imglib2.cache.ref.BoundedSoftRefLoaderCache;
import net.imglib2.cache.ref.GuardedStrongRefLoaderCache;
import net.imglib2.cache.ref.SoftRefLoaderCache;
import net.imglib2.cache.ref.WeakRefLoaderCache;

/**
 * Which ImgLib2 cache used in {@link PyramidBackend#read(java.net.URI, ReadOptions)}
 * keeps the loaded cells (chunks) of each resolution level in. Immutable.
 * <p>
 * A soft reference is freed only when memory runs low, a weak one at the next
 * garbage collection once nothing else uses the cell, a strong one never.
 *
 * <table>
 * <caption>The cell caches</caption>
 * <tr><th>{@code CellCacheConfig}</th><th>ImgLib2 class</th><th>Bound</th><th>Cells kept</th></tr>
 * <tr><td>{@link #softRef()} (default)</td><td>{@link SoftRefLoaderCache}</td><td>none</td><td>all, until memory runs low</td></tr>
 * <tr><td>{@link #weakRef()}</td><td>{@link WeakRefLoaderCache}</td><td>none</td><td>none beyond those still in use</td></tr>
 * <tr><td>{@link #boundedSoftRef(long) boundedSoftRef( n )}</td><td>{@link BoundedSoftRefLoaderCache}</td><td>n</td><td>up to n recently used ones until memory runs low, the rest weakly</td></tr>
 * <tr><td>{@link #guardedStrongRef(long) guardedStrongRef( n )}</td><td>{@link GuardedStrongRefLoaderCache}</td><td>n</td><td>up to n for sure, the rest weakly</td></tr>
 * </table>
 */
public final class CellCacheConfig
{
	private enum Type
	{
		SOFT_REF, WEAK_REF, BOUNDED_SOFT_REF, GUARDED_STRONG_REF
	}

	private static final CellCacheConfig SOFT_REF = new CellCacheConfig( Type.SOFT_REF, 0 );

	private static final CellCacheConfig WEAK_REF = new CellCacheConfig( Type.WEAK_REF, 0 );

	private final Type type;

	private final long maxCells;

	private CellCacheConfig( final Type type, final long maxCells )
	{
		this.type = type;
		this.maxCells = maxCells;
	}

	/**
	 * A {@link SoftRefLoaderCache}: every loaded cell stays until memory runs low.
	 * The default.
	 *
	 * @return the cell cache
	 */
	public static CellCacheConfig softRef()
	{
		return SOFT_REF;
	}

	/**
	 * A {@link WeakRefLoaderCache}: no cell stays beyond its use, for callers that
	 * cache pixels themselves.
	 *
	 * @return the cell cache
	 */
	public static CellCacheConfig weakRef()
	{
		return WEAK_REF;
	}

	/**
	 * A {@link BoundedSoftRefLoaderCache}: up to {@code maxCells} recently used
	 * cells stay until memory runs low, the others only weakly. A generous bound
	 * is safe.
	 *
	 * @param maxCells the number of cells held softly, at least 1
	 * @return the cell cache
	 * @throws IllegalArgumentException if {@code maxCells} is less than 1 or more
	 *   than {@link Integer#MAX_VALUE}
	 */
	public static CellCacheConfig boundedSoftRef( final long maxCells )
	{
		return new CellCacheConfig( Type.BOUNDED_SOFT_REF, checkMaxCells( maxCells, Integer.MAX_VALUE ) );
	}

	/**
	 * A {@link GuardedStrongRefLoaderCache}: up to {@code maxCells} cells stay for
	 * sure, the others only weakly. Which ones stay is decided by Caffeine, not
	 * strictly by the last use. A bound that does not fit into memory causes an
	 * {@link OutOfMemoryError}.
	 *
	 * @param maxCells the number of cells held strongly, at least 1
	 * @return the cell cache
	 * @throws IllegalArgumentException if {@code maxCells} is less than 1
	 */
	public static CellCacheConfig guardedStrongRef( final long maxCells )
	{
		return new CellCacheConfig( Type.GUARDED_STRONG_REF, checkMaxCells( maxCells, Long.MAX_VALUE ) );
	}

	private static long checkMaxCells( final long maxCells, final long limit )
	{
		if ( maxCells < 1 || maxCells > limit )
			throw new IllegalArgumentException( "maxCells must be between 1 and " + limit + ", use weakRef() for none: " + maxCells );
		return maxCells;
	}

	/**
	 * @param <V> the cell type of the backend
	 * @return a new, empty cache of this kind, for one resolution level: the
	 *   ImgLib2 class listed for it in the table of {@link CellCacheConfig}
	 */
	public < V > LoaderCache< Long, V > createLoaderCache()
	{
		switch ( type )
		{
		case WEAK_REF:
			return new WeakRefLoaderCache<>();
		case BOUNDED_SOFT_REF:
			return new BoundedSoftRefLoaderCache<>( ( int ) maxCells );
		case GUARDED_STRONG_REF:
			return new GuardedStrongRefLoaderCache<>( maxCells );
		case SOFT_REF:
		default:
			return new SoftRefLoaderCache<>();
		}
	}

	@Override
	public boolean equals( final Object o )
	{
		if ( !( o instanceof CellCacheConfig ) )
			return false;
		final CellCacheConfig other = ( CellCacheConfig ) o;
		return type == other.type && maxCells == other.maxCells;
	}

	@Override
	public int hashCode()
	{
		return Objects.hash( type, maxCells );
	}

	@Override
	public String toString()
	{
		switch ( type )
		{
		case WEAK_REF:
			return "weakRef()";
		case BOUNDED_SOFT_REF:
			return "boundedSoftRef(" + maxCells + ")";
		case GUARDED_STRONG_REF:
			return "guardedStrongRef(" + maxCells + ")";
		case SOFT_REF:
		default:
			return "softRef()";
		}
	}
}
