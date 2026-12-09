/*-
 * #%L
 * OME-Zarr extras for Fiji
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
package ome.zarr.fiji.bdv;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.type.numeric.ARGBType;

import org.junit.jupiter.api.Test;
import org.scijava.Context;

import bdv.BigDataViewer;
import bdv.cache.CacheControl;
import bdv.tools.brightness.ConverterSetup;
import bdv.viewer.BasicViewerState;
import bdv.viewer.DisplayMode;
import bdv.viewer.SourceAndConverter;
import bdv.viewer.ViewerState;
import bdv.viewer.render.MultiResolutionRenderer;
import bdv.viewer.render.RenderTarget;
import bdv.viewer.render.awt.BufferedImageRenderResult;
import ome.zarr.ZarrTestUtils;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.zarrjava.ZarrJavaPyramidBackend;

/**
 * Renders the six {@code transformation_testing} datasets fused into one
 * BigDataViewer view, each in its own color, and compares the result with a
 * reference image, so a change in how OME-Zarr v0.6 transformations reach the
 * source transforms shows up as a picture a human can check.
 * <p>
 * The rendering is off-screen with BigDataViewer's own renderer, as its movie
 * recorder does, so it needs no window. If the reference must change on
 * purpose, copy the {@value #ACTUAL} this test writes on failure over the
 * reference in {@code test-shared}, after looking at it.
 */
class TransformationRenderingTest
{
	private static final String DIR = "ome/zarr/testdata/transformation_testing/";

	private static final String REFERENCE = DIR + "transformations_rendered_expected.png";

	private static final String ACTUAL = "target/transformations_rendered_actual.png";

	/** Dataset and its color; overlapping sources add up. */
	private static final Object[][] DATASETS = {
			{ "no_transformation", 0xffffff },
			{ "rotation_90_clockwise", 0xff0000 },
			{ "translation_x", 0x00ff00 },
			{ "translation_y", 0x0000ff },
			{ "shear_45", 0xffff00 },
			{ "scale_0.5", 0xff00ff } };

	/** World x spans [-256, 512] (rotation to shear) and y [0, 288] (translation_y), plus a margin. */
	private static final int WIDTH = 800;

	private static final int HEIGHT = 320;

	/**
	 * The share of pixels that may differ from the reference, for rounding at
	 * pixel edges. A wrong transform moves a whole 256 × 256 image.
	 */
	private static final double MAX_DIFFERING_PIXELS = 0.001;

	@Test
	void testRenderedTransformations() throws URISyntaxException, IOException
	{
		try (Context context = new Context())
		{
			BufferedImage actual = render( context );
			BufferedImage expected = ImageIO.read( ZarrTestUtils.resourcePath( REFERENCE ).toFile() );
			double differing = differingPixels( expected, actual );
			if ( differing > MAX_DIFFERING_PIXELS )
				ImageIO.write( actual, "png", new File( ACTUAL ) );
			assertTrue( differing <= MAX_DIFFERING_PIXELS, () -> String.format(
					"%.2f%% of the pixels differ from %s, see %s", 100 * differing, REFERENCE, ACTUAL ) );
		}
	}

	private static BufferedImage render( final Context context ) throws URISyntaxException
	{
		ViewerState state = new BasicViewerState();
		List< SourceAndConverter< ? > > sources = new ArrayList<>();
		for ( int i = 0; i < DATASETS.length; i++ )
		{
			PyramidContents< ? > contents = new ZarrJavaPyramidBackend()
					.read( ZarrTestUtils.resourcePath( DIR + DATASETS[ i ][ 0 ] + ".ome.zarr" ).toUri() );
			SourceAndConverter< ? > source = new PyramidalBdv<>( context, contents ).asSources().get( 0 );
			ConverterSetup setup = BigDataViewer.createConverterSetup( source, i );
			setup.setColor( new ARGBType( 0xff000000 | ( Integer ) DATASETS[ i ][ 1 ] ) );
			setup.setDisplayRange( 0, 255 );
			sources.add( source );
		}
		state.addSources( sources );
		state.setSourcesActive( sources, true );
		state.setDisplayMode( DisplayMode.FUSED );
		state.setNumTimepoints( 1 );
		AffineTransform3D viewerTransform = new AffineTransform3D();
		viewerTransform.translate( 272, 16, 0 );
		state.setViewerTransform( viewerTransform );

		Target target = new Target();
		MultiResolutionRenderer renderer = new MultiResolutionRenderer( target, () -> {}, new double[] { 1 }, 0, 1,
				null, false, new CacheControl.Dummy() );
		renderer.requestRepaint();
		renderer.paint( state );
		renderer.kill();
		return opaque( target.renderResult.getBufferedImage() );
	}

	/** Without sources, BigDataViewer leaves pixels transparent; show them black. */
	private static BufferedImage opaque( final BufferedImage image )
	{
		BufferedImage rgb = new BufferedImage( image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB );
		rgb.getGraphics().drawImage( image, 0, 0, null );
		return rgb;
	}

	private static double differingPixels( final BufferedImage expected, final BufferedImage actual )
	{
		if ( expected.getWidth() != actual.getWidth() || expected.getHeight() != actual.getHeight() )
			return 1;
		long differing = 0;
		for ( int y = 0; y < expected.getHeight(); y++ )
			for ( int x = 0; x < expected.getWidth(); x++ )
				if ( expected.getRGB( x, y ) != actual.getRGB( x, y ) )
					differing++;
		return differing / ( double ) ( expected.getWidth() * expected.getHeight() );
	}

	/** Keeps the one render result, like the target of BigDataViewer's movie recorder. */
	private static class Target implements RenderTarget< BufferedImageRenderResult >
	{
		final BufferedImageRenderResult renderResult = new BufferedImageRenderResult();

		@Override
		public BufferedImageRenderResult getReusableRenderResult()
		{
			return renderResult;
		}

		@Override
		public BufferedImageRenderResult createRenderResult()
		{
			return new BufferedImageRenderResult();
		}

		@Override
		public void setRenderResult( final BufferedImageRenderResult result )
		{
			// the test reads the reusable render result, so nothing to hand over
		}

		@Override
		public int getWidth()
		{
			return WIDTH;
		}

		@Override
		public int getHeight()
		{
			return HEIGHT;
		}
	}
}
