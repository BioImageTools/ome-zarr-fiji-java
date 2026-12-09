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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import net.imglib2.realtransform.AffineTransform3D;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import ome.zarr.ZarrTestUtils;
import ome.zarr.imglib2.PyramidContents;

/**
 * Tests that {@link ZarrJavaPyramidBackend} applies the multiscales-level
 * coordinate transformations of OME-Zarr v0.6 images, read by
 * {@link MultiscaleTransformV06}.
 * <p>
 * The datasets under {@code transformation_testing} hold one transformation
 * type each; the edge cases are written to a temporary directory as metadata
 * only, since the arrays are never read.
 */
class MultiscaleTransformV06Test
{
	private static final String DIR = "ome/zarr/testdata/transformation_testing/";

	private static final double DELTA = 1e-12;

	/**
	 * The dataset name and its multiscales transformation in imglib2 (x, y, z)
	 * order, row-packed as in {@link AffineTransform3D#set(double...)}.
	 */
	static Stream< Arguments > transformationDatasets()
	{
		return Stream.of(
				arguments( "rotation_90_clockwise", new double[] {
						0, -1, 0, 0,
						1, 0, 0, 0,
						0, 0, 1, 0 } ),
				arguments( "translation_x", new double[] {
						1, 0, 0, 32,
						0, 1, 0, 0,
						0, 0, 1, 0 } ),
				arguments( "translation_y", new double[] {
						1, 0, 0, 0,
						0, 1, 0, 32,
						0, 0, 1, 0 } ),
				arguments( "shear_45", new double[] {
						1, 1, 0, 0,
						0, 1, 0, 0,
						0, 0, 1, 0 } ),
				arguments( "scale_0.5", new double[] {
						0.5, 0, 0, 0,
						0, 0.5, 0, 0,
						0, 0, 1, 0 } ) );
	}

	@ParameterizedTest
	@MethodSource( "transformationDatasets" )
	void testMultiscaleTransformation( final String name, final double[] multiscaleTransform )
			throws URISyntaxException
	{
		PyramidContents< ? > reference = read( "no_transformation" );
		PyramidContents< ? > contents = read( name );
		assertEquals( name, contents.name() );
		assertEquals( 2, contents.numResolutionLevels() );
		AffineTransform3D m = new AffineTransform3D();
		m.set( multiscaleTransform );
		for ( int level = 0; level < 2; level++ )
			assertTransform( reference.transform( level ).copy().preConcatenate( m ), contents.transform( level ) );
	}

	@Test
	void testNoTransformation() throws URISyntaxException
	{
		PyramidContents< ? > contents = read( "no_transformation" );
		assertEquals( "no_transformation", contents.name() );
		assertTransform( new AffineTransform3D(), contents.transform( 0 ) );
	}

	/** A level opened on its own still gets the transformation of its parent multiscales group. */
	@Test
	void testLevelOfTransformedParent() throws URISyntaxException
	{
		PyramidContents< ? > contents = new ZarrJavaPyramidBackend()
				.read( ZarrTestUtils.resourcePath( DIR + "rotation_90_clockwise.ome.zarr/s1" ).toUri() );
		assertEquals( 1, contents.numResolutionLevels() );
		assertTransform( read( "rotation_90_clockwise" ).transform( 1 ), contents.transform( 0 ) );
	}

	@Test
	void testSequence( @TempDir final Path dir ) throws IOException
	{
		String sequence = "{\"type\": \"sequence\", " + PHYSICAL_TO_WORLD + ", \"transformations\": ["
				+ "{\"type\": \"scale\", \"scale\": [2.0, 3.0]},"
				+ "{\"type\": \"translation\", \"translation\": [10.0, 20.0]}]}";
		assertTransform( new double[] {
				3, 0, 0, 20,
				0, 2, 0, 10,
				0, 0, 1, 0 }, readTransform( dir, YX, sequence ) );
	}

	@Test
	void testIdentity( @TempDir final Path dir ) throws IOException
	{
		String identity = "{\"type\": \"identity\", " + PHYSICAL_TO_WORLD + "}";
		assertTransform( new AffineTransform3D(), readTransform( dir, YX, identity ) );
	}

	/** An output coordinate system that is not declared is taken to have the intrinsic axes. */
	@Test
	void testUndeclaredOutput( @TempDir final Path dir ) throws IOException
	{
		String scale = "{\"type\": \"scale\", \"input\": {\"name\": \"physical\"}, \"output\": {\"name\": \"elsewhere\"}, "
				+ "\"scale\": [2.0, 3.0]}";
		assertTransform( new double[] {
				3, 0, 0, 0,
				0, 2, 0, 0,
				0, 0, 1, 0 }, readTransform( dir, YX, scale ) );
	}

	/** In 3D, the z row and column of the zarr matrix land in the imglib2 z row and column. */
	@Test
	void testAffine3D( @TempDir final Path dir ) throws IOException
	{
		String affine = "{\"type\": \"affine\", " + PHYSICAL_TO_WORLD + ", \"affine\": ["
				+ "[2.0, 0.0, 0.0, 5.0],"
				+ "[0.0, 0.0, 1.0, 0.0],"
				+ "[0.0, -1.0, 0.0, 0.0]]}";
		assertTransform( new double[] {
				0, -1, 0, 0,
				1, 0, 0, 0,
				0, 0, 2, 5 }, readTransform( dir, ZYX, affine ) );
	}

	/** Time and channel rows and columns are dropped; only x, y and z reach BigDataViewer. */
	@Test
	void testNonSpatialAxesIgnored( @TempDir final Path dir ) throws IOException
	{
		String translation = "{\"type\": \"translation\", " + PHYSICAL_TO_WORLD
				+ ", \"translation\": [1.0, 2.0, 3.0, 4.0, 5.0]}";
		assertTransform( new double[] {
				1, 0, 0, 5,
				0, 1, 0, 4,
				0, 0, 1, 3 }, readTransform( dir, TCZYX, translation ) );
	}

	/**
	 * Transformations that cannot be a BigDataViewer source transform, or do not
	 * start in the intrinsic coordinate system, leave the image untransformed.
	 */
	@ParameterizedTest
	@ValueSource( strings = {
			// non-linear
			"{\"type\": \"displacements\", " + PHYSICAL_TO_WORLD + ", \"path\": \"displacements\"}",
			// parameters stored in an array
			"{\"type\": \"affine\", " + PHYSICAL_TO_WORLD + ", \"path\": \"affine\"}",
			// wrong dimensionality
			"{\"type\": \"scale\", " + PHYSICAL_TO_WORLD + ", \"scale\": [2.0, 2.0, 2.0]}",
			"{\"type\": \"translation\", " + PHYSICAL_TO_WORLD + ", \"translation\": [2.0]}",
			"{\"type\": \"rotation\", " + PHYSICAL_TO_WORLD + ", \"rotation\": [[1.0, 0.0]]}",
			"{\"type\": \"affine\", " + PHYSICAL_TO_WORLD + ", \"affine\": [[1.0, 0.0], [0.0, 1.0]]}",
			// a sequence with an unsupported step
			"{\"type\": \"sequence\", " + PHYSICAL_TO_WORLD + ", \"transformations\": ["
					+ "{\"type\": \"scale\", \"scale\": [2.0, 2.0]},"
					+ "{\"type\": \"displacements\", \"path\": \"displacements\"}]}",
			// starts in another coordinate system
			"{\"type\": \"scale\", \"input\": {\"name\": \"world\"}, \"output\": {\"name\": \"physical\"}, "
					+ "\"scale\": [2.0, 2.0]}",
			// starts in an array of another image
			"{\"type\": \"scale\", \"input\": {\"path\": \"s0\"}, \"output\": {\"name\": \"world\"}, "
					+ "\"scale\": [2.0, 2.0]}" } )
	void testUnsupportedTransformationIgnored( final String transformation, @TempDir final Path dir )
			throws IOException
	{
		assertTransform( new AffineTransform3D(), readTransform( dir, YX, transformation ) );
	}

	private static final String PHYSICAL_TO_WORLD =
			"\"input\": {\"name\": \"physical\"}, \"output\": {\"name\": \"world\"}";

	private static final String[] YX = { "y", "x" };

	private static final String[] ZYX = { "z", "y", "x" };

	private static final String[] TCZYX = { "t", "c", "z", "y", "x" };

	private static PyramidContents< ? > read( final String name ) throws URISyntaxException
	{
		return new ZarrJavaPyramidBackend().read( ZarrTestUtils.resourcePath( DIR + name + ".ome.zarr" ).toUri() );
	}

	/**
	 * Writes a v0.6 image with one 4-pixel-wide level at scale 1 and the given
	 * multiscales transformation, and returns the level's transform as read.
	 */
	private static AffineTransform3D readTransform( final Path dir, final String[] axisNames,
			final String transformation ) throws IOException
	{
		StringBuilder axes = new StringBuilder();
		StringBuilder ones = new StringBuilder();
		StringBuilder shape = new StringBuilder();
		StringBuilder quotedNames = new StringBuilder();
		for ( int i = 0; i < axisNames.length; i++ )
		{
			String sep = i == 0 ? "" : ", ";
			String type = "t".equals( axisNames[ i ] ) ? "time" : "c".equals( axisNames[ i ] ) ? "channel" : "space";
			axes.append( sep ).append( "{\"name\": \"" ).append( axisNames[ i ] ).append( "\", \"type\": \"" )
					.append( type ).append( "\"}" );
			ones.append( sep ).append( "1.0" );
			shape.append( sep ).append( "4" );
			quotedNames.append( sep ).append( '"' ).append( axisNames[ i ] ).append( '"' );
		}
		Path image = dir.resolve( "image.ome.zarr" );
		Files.createDirectories( image.resolve( "s0" ) );
		write( image.resolve( "zarr.json" ), "{\"zarr_format\": 3, \"node_type\": \"group\", \"attributes\": "
				+ "{\"ome\": {\"version\": \"0.6\", \"multiscales\": [{\"name\": \"image\", \"coordinateSystems\": ["
				+ "{\"name\": \"physical\", \"axes\": [" + axes + "]},"
				+ "{\"name\": \"world\", \"axes\": [" + axes + "]}],"
				+ "\"datasets\": [{\"path\": \"s0\", \"coordinateTransformations\": [{\"type\": \"scale\", "
				+ "\"input\": {\"path\": \"s0\"}, \"output\": {\"name\": \"physical\"}, \"scale\": [" + ones + "]}]}],"
				+ "\"coordinateTransformations\": [" + transformation + "]}]}}}" );
		write( image.resolve( "s0" ).resolve( "zarr.json" ), "{\"zarr_format\": 3, \"node_type\": \"array\", "
				+ "\"shape\": [" + shape + "], \"data_type\": \"uint8\", "
				+ "\"chunk_grid\": {\"name\": \"regular\", \"configuration\": {\"chunk_shape\": [" + shape + "]}}, "
				+ "\"chunk_key_encoding\": {\"name\": \"default\", \"configuration\": {\"separator\": \"/\"}}, "
				+ "\"fill_value\": 0, \"codecs\": [{\"name\": \"bytes\"}], "
				+ "\"dimension_names\": [" + quotedNames + "]}" );
		return new ZarrJavaPyramidBackend().read( image.toUri() ).transform( 0 );
	}

	private static void write( final Path file, final String content ) throws IOException
	{
		Files.write( file, content.getBytes( StandardCharsets.UTF_8 ) );
	}

	private static void assertTransform( final double[] expected, final AffineTransform3D actual )
	{
		assertArrayEquals( expected, actual.getRowPackedCopy(), DELTA, actual::toString );
	}

	private static void assertTransform( final AffineTransform3D expected, final AffineTransform3D actual )
	{
		assertTransform( expected.getRowPackedCopy(), actual );
	}
}
