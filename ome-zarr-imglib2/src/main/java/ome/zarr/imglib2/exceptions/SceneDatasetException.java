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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Thrown by {@link ome.zarr.imglib2.PyramidBackend#read} when an OME-Zarr
 * location is a scene (OME-Zarr 0.6): a group that holds no image of its own,
 * only the transformations that place the images below it in a common
 * coordinate system. Read it with
 * {@link ome.zarr.imglib2.PyramidBackend#readScene} instead.
 * <p>
 * A scene is a container of several images, so callers that only know
 * {@link MultiImageDatasetException} still report it sensibly.
 */
public class SceneDatasetException extends MultiImageDatasetException
{

	private final List< String > imagePaths;

	/**
	 * @param path location of the scene
	 * @param imagePaths paths of the images the scene places, relative to {@code path}
	 */
	public SceneDatasetException( final String path, final List< String > imagePaths )
	{
		super( path );
		this.imagePaths = Collections.unmodifiableList( new ArrayList<>( imagePaths ) );
	}

	/**
	 * @return the paths of the images the scene places, relative to the scene
	 */
	public List< String > getImagePaths()
	{
		return imagePaths;
	}
}
