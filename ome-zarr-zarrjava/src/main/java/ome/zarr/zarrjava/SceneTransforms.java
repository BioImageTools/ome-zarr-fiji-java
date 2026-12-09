/*-
 * #%L
 * OME-Zarr reader based on zarr-java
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
package ome.zarr.zarrjava;

import java.lang.invoke.MethodHandles;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.zarr.conventions.ome.metadata.Axis;
import dev.zarr.conventions.ome.v0_6.Scene;
import dev.zarr.conventions.ome.v0_6.metadata.CoordinateSystem;
import dev.zarr.conventions.ome.v0_6.metadata.MultiscalesEntry;
import dev.zarr.conventions.ome.v0_6.metadata.SceneMetadata;
import dev.zarr.conventions.ome.v0_6.metadata.transform.CoordinateSystemRef;
import dev.zarr.conventions.ome.v0_6.metadata.transform.CoordinateTransformation;

import net.imglib2.realtransform.AffineTransform3D;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Places the images of an OME-Zarr 0.6 scene in its reference coordinate
 * system.
 * <p>
 * The coordinate systems of the scene and of its images are the nodes of a
 * graph whose edges are the transformations of the scene and of the images'
 * multiscales. An image may be several hops away from the reference, and an
 * edge may point either way (the specification's "multi-hop" example points two
 * images at a third one), so this walks the graph breadth-first from the
 * reference and inverts edges that point towards it.
 * <p>
 * The reference is the scene's first coordinate system, as the specification
 * recommends, else the output of its first transformation. Edges that
 * {@link MultiscaleTransformV06#toAffine3D} cannot convert are skipped with a
 * warning, so an image reachable only through them is not placed.
 */
final class SceneTransforms
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	private SceneTransforms()
	{}

	/**
	 * Paths of the images the scene's transformations refer to, in order of
	 * first mention.
	 */
	static List< String > imagePaths( final SceneMetadata scene )
	{
		final Set< String > paths = new LinkedHashSet<>();
		for ( final CoordinateTransformation ct : transformationsOf( scene ) )
		{
			addPath( paths, ct.getInput() );
			addPath( paths, ct.getOutput() );
		}
		return new ArrayList<>( paths );
	}

	private static void addPath( final Set< String > paths, final CoordinateSystemRef ref )
	{
		final String path = ref == null ? null : Scene.normalizeCoordinateTransformPath( ref.path );
		if ( path != null && !path.isEmpty() )
			paths.add( path );
	}

	/**
	 * For each image of {@code images} that is connected to the reference
	 * coordinate system, the transform from its intrinsic coordinate system
	 * into the reference.
	 *
	 * @param scene the scene metadata
	 * @param images the multiscales entries of the scene's images, by path
	 * @param location the scene's location, for log messages
	 * @return the transforms by image path; images that are not connected are missing
	 */
	static Map< String, AffineTransform3D > toReference( final SceneMetadata scene,
			final Map< String, MultiscalesEntry > images, final Object location )
	{
		final Graph graph = new Graph( scene, images, location );
		for ( final CoordinateTransformation ct : transformationsOf( scene ) )
			graph.addEdge( ct, ref( ct.getInput() ), ref( ct.getOutput() ) );
		for ( final Map.Entry< String, MultiscalesEntry > image : images.entrySet() )
			addMultiscaleEdges( graph, image.getKey(), image.getValue() );

		final CoordinateSystemRef reference = reference( scene );
		final Map< CoordinateSystemRef, AffineTransform3D > toReference = graph.walkFrom( reference );
		final Map< String, AffineTransform3D > result = new LinkedHashMap<>();
		for ( final Map.Entry< String, MultiscalesEntry > image : images.entrySet() )
		{
			final CoordinateSystem intrinsic = image.getValue().intrinsicCoordinateSystem();
			final AffineTransform3D t = intrinsic == null ? null
					: toReference.get( new CoordinateSystemRef( intrinsic.name, image.getKey() ) );
			if ( t != null )
				result.put( image.getKey(), t );
			else
				logger.warn( "Image '{}' of the scene at {} is not connected to its coordinate system '{}' by "
						+ "transformations that can be shown, leaving it out", image.getKey(), location, reference.name );
		}
		return result;
	}

	/**
	 * The edges of an image's multiscales-level transformations. One end is the
	 * intrinsic coordinate system, which a missing input or output stands for.
	 * Transformations into a label image are skipped: they place the label
	 * image, not this one.
	 */
	private static void addMultiscaleEdges( final Graph graph, final String path, final MultiscalesEntry entry )
	{
		final CoordinateSystem intrinsic = entry.intrinsicCoordinateSystem();
		if ( entry.coordinateTransformations == null || intrinsic == null )
			return;
		for ( final CoordinateTransformation ct : entry.coordinateTransformations )
		{
			final CoordinateSystemRef input = ct.getInput();
			final CoordinateSystemRef output = ct.getOutput();
			if ( ( input != null && input.path != null ) || ( output != null && output.path != null ) )
				continue;
			graph.addEdge( ct,
					new CoordinateSystemRef( input == null || input.name == null ? intrinsic.name : input.name, path ),
					new CoordinateSystemRef( output == null || output.name == null ? intrinsic.name : output.name, path ) );
		}
	}

	private static CoordinateSystemRef reference( final SceneMetadata scene )
	{
		if ( scene.coordinateSystems != null && !scene.coordinateSystems.isEmpty() )
			return new CoordinateSystemRef( scene.coordinateSystems.get( 0 ).name, null );
		final List< CoordinateTransformation > transformations = transformationsOf( scene );
		return transformations.isEmpty() ? new CoordinateSystemRef( null, null ) : ref( transformations.get( 0 ).getOutput() );
	}

	/** {@code ref} with its path normalized, so that equal references are equal keys. */
	private static CoordinateSystemRef ref( final CoordinateSystemRef ref )
	{
		if ( ref == null )
			return null;
		final String path = Scene.normalizeCoordinateTransformPath( ref.path );
		return new CoordinateSystemRef( ref.name, path == null || path.isEmpty() ? null : path );
	}

	private static List< CoordinateTransformation > transformationsOf( final SceneMetadata scene )
	{
		return scene.coordinateTransformations == null ? new ArrayList<>() : scene.coordinateTransformations;
	}

	/** Coordinate systems with, for each, the transforms from its neighbours into it. */
	private static final class Graph
	{
		private final SceneMetadata scene;

		private final Map< String, MultiscalesEntry > images;

		private final Object location;

		private final Map< CoordinateSystemRef, Map< CoordinateSystemRef, AffineTransform3D > > into = new HashMap<>();

		Graph( final SceneMetadata scene, final Map< String, MultiscalesEntry > images, final Object location )
		{
			this.scene = scene;
			this.images = images;
			this.location = location;
		}

		/** Adds {@code ct}, which maps {@code from} to {@code to}, in both directions where it can. */
		void addEdge( final CoordinateTransformation ct, final CoordinateSystemRef from, final CoordinateSystemRef to )
		{
			if ( from == null || to == null || from.name == null || to.name == null )
			{
				logger.warn( "Ignoring a coordinate transformation of type '{}' at {}: it does not name both its "
						+ "input and its output", ct.getType(), location );
				return;
			}
			final List< Axis > fromAxes = axesOf( from );
			final List< Axis > toAxes = axesOf( to );
			if ( fromAxes == null || toAxes == null )
			{
				logger.warn( "Ignoring the coordinate transformation from {} to {} at {}: coordinate system {} is not "
						+ "defined", from, to, location, fromAxes == null ? from : to );
				return;
			}
			final AffineTransform3D t;
			try
			{
				t = MultiscaleTransformV06.toAffine3D( ct, fromAxes, toAxes );
			}
			catch ( IllegalArgumentException e )
			{
				logger.warn( "Ignoring the coordinate transformation of type '{}' from {} to {} at {}: {}",
						ct.getType(), from, to, location, e.getMessage() );
				return;
			}
			into.computeIfAbsent( to, k -> new HashMap<>() ).put( from, t );
			if ( isInvertible( t ) )
				into.computeIfAbsent( from, k -> new HashMap<>() ).put( to, t.inverse() );
		}

		/** Transform from each coordinate system reachable from {@code reference} into it. */
		Map< CoordinateSystemRef, AffineTransform3D > walkFrom( final CoordinateSystemRef reference )
		{
			final Map< CoordinateSystemRef, AffineTransform3D > toReference = new HashMap<>();
			toReference.put( reference, new AffineTransform3D() );
			final Deque< CoordinateSystemRef > queue = new ArrayDeque<>();
			queue.add( reference );
			while ( !queue.isEmpty() )
			{
				final CoordinateSystemRef node = queue.poll();
				final Map< CoordinateSystemRef, AffineTransform3D > neighbours = into.get( node );
				if ( neighbours == null )
					continue;
				for ( final Map.Entry< CoordinateSystemRef, AffineTransform3D > neighbour : neighbours.entrySet() )
				{
					if ( toReference.containsKey( neighbour.getKey() ) )
						continue;
					// neighbour -> node -> reference
					toReference.put( neighbour.getKey(), toReference.get( node ).copy().concatenate( neighbour.getValue() ) );
					queue.add( neighbour.getKey() );
				}
			}
			return toReference;
		}

		private List< Axis > axesOf( final CoordinateSystemRef ref )
		{
			final List< CoordinateSystem > systems;
			if ( ref.path == null )
				systems = scene.coordinateSystems;
			else
			{
				final MultiscalesEntry entry = images.get( ref.path );
				systems = entry == null ? null : entry.coordinateSystems;
			}
			if ( systems == null )
				return null;
			for ( final CoordinateSystem cs : systems )
				if ( ref.name.equals( cs.name ) )
					return cs.axes;
			return null;
		}

		private static boolean isInvertible( final AffineTransform3D t )
		{
			final double det = t.get( 0, 0 ) * ( t.get( 1, 1 ) * t.get( 2, 2 ) - t.get( 1, 2 ) * t.get( 2, 1 ) )
					- t.get( 0, 1 ) * ( t.get( 1, 0 ) * t.get( 2, 2 ) - t.get( 1, 2 ) * t.get( 2, 0 ) )
					+ t.get( 0, 2 ) * ( t.get( 1, 0 ) * t.get( 2, 1 ) - t.get( 1, 1 ) * t.get( 2, 0 ) );
			return Math.abs( det ) > 1e-12;
		}
	}
}
