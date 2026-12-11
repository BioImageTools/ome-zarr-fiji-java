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

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * Thrown when the OME-Zarr version declared by the dataset is not one the
 * selected backend can read (see
 * {@link ome.zarr.imglib2.PyramidBackend#supportedOmeVersions()}).
 * <p>
 */
public class UnsupportedOmeVersionException extends RuntimeException
{

	private final String version;

	private final String backendName;

	private final Set< String > supportedVersions;

	/**
	 * @param path location of the dataset
	 * @param version OME-Zarr version the dataset declares
	 * @param backendName display name of the backend that cannot read it
	 * @param supportedVersions the versions that backend can read
	 */
	public UnsupportedOmeVersionException( final String path, final String version, final String backendName,
			final Set< String > supportedVersions )
	{
		super( "The dataset at path " + path + " declares OME-Zarr version " + version + ", which the " + backendName
				+ " backend cannot read (supported: " + String.join( ", ", new TreeSet<>( supportedVersions ) ) + ")." );
		this.version = version;
		this.backendName = backendName;
		this.supportedVersions = Collections.unmodifiableSet( new TreeSet<>( supportedVersions ) );
	}

	/** OME-Zarr version the dataset declares. */
	public String getVersion()
	{
		return version;
	}

	/** Display name of the backend that cannot read the dataset. */
	public String getBackendName()
	{
		return backendName;
	}

	/** The versions that backend can read, sorted. */
	public Set< String > getSupportedVersions()
	{
		return supportedVersions;
	}
}
