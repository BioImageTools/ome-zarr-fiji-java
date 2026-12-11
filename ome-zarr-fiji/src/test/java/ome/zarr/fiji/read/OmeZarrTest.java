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
package ome.zarr.fiji.read;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.imagej.DatasetService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.scijava.Context;
import org.scijava.display.DisplayService;

import org.scijava.convert.ConvertService;

import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import bdv.cache.CacheControl;
import bdv.util.BdvHandle;
import bdv.viewer.BasicViewerState;
import bdv.viewer.DisplayMode;
import bdv.viewer.SourceAndConverter;
import bdv.viewer.ViewerState;
import bdv.viewer.render.MultiResolutionRenderer;
import bdv.viewer.render.RenderTarget;
import bdv.viewer.render.awt.BufferedImageRenderResult;
import ij.ImageListener;
import ij.ImagePlus;
import ij.WindowManager;
import ij.gui.ImageWindow;
import ij.gui.Roi;
import net.imagej.Dataset;
import net.imglib2.realtransform.AffineTransform3D;
import net.imglib2.type.numeric.ARGBType;

import javax.swing.SwingUtilities;

import ome.zarr.ZarrTestUtils;
import ome.zarr.fiji.bdv.PyramidalBdv;
import ome.zarr.fiji.ij.PyramidalDataset;
import ome.zarr.fiji.plugins.PyramidalService;
import ome.zarr.imglib2.CellCacheConfig;
import ome.zarr.imglib2.PyramidBackend;
import ome.zarr.imglib2.PyramidBackendTestBase;
import ome.zarr.imglib2.PyramidContents;
import ome.zarr.n5.N5PyramidBackend;
import ome.zarr.zarrjava.ZarrJavaPyramidBackend;

/**
 * Direct coverage of the fiji-layer {@link OmeZarr}: it reads and opens a
 * dataset in ImageJ and BigDataViewer for either backend implementation,
 * without going through any fiji-ui settings or dialogs.
 * <p>
 */
class OmeZarrTest
{
	private static final String DATASET = "ome/zarr/testdata/5d_testing/5d_dataset_v4.ome.zarr";

	private static final String LABEL_DATASET = "ome/zarr/testdata/label_testing/label_colors.ome.zarr";

	static Stream< PyramidBackend > backends()
	{
		return Stream.of( new N5PyramidBackend(), new ZarrJavaPyramidBackend() );
	}

	static Stream< String > omeZarrExamples()
	{
		return ZarrTestUtils.omeZarrExamples();
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	void readContentsLoadsWithChosenBackend( PyramidBackend backend ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend );
			PyramidContents< ? > contents = omeZarr.readContents();
			assertNotNull( contents );
			assertEquals( 2, contents.numResolutionLevels() );
			assertEquals( 3, contents.numChannels() );
		}
	}

	/** The way an opener drops the cell cache of an {@code OmeZarr}. */
	@ParameterizedTest
	@MethodSource( "backends" )
	void withCellCacheConfigReadsWithThatCache( PyramidBackend backend ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			OmeZarr softRef = new OmeZarr( path.toUri(), context, backend );
			OmeZarr weakRef = softRef.withCellCacheConfig( CellCacheConfig.weakRef() );
			assertNotSame( softRef.readContents(), weakRef.readContents() );
			// level 0 of this dataset has 4 timepoints x 3 channels = 12 cells
			PyramidBackendTestBase.assertCellsKeptAfterGc( softRef.readContents(), 12 );
			PyramidBackendTestBase.assertCellsKeptAfterGc( weakRef.readContents(), 0 );
		}
	}

	@ParameterizedTest
	@MethodSource( "omeZarrExamples" )
	void showInImageJShowsDataset( String resource ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( resource );
		try (Context context = new Context())
		{
			new OmeZarr( path.toUri(), context, new N5PyramidBackend() ).showInImageJ();

			DatasetService datasetService = context.getService( DatasetService.class );
			assertEquals( 1, datasetService.getDatasets().size() );

			DisplayService displayService = context.getService( DisplayService.class );
			SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the show
			assertNotNull( displayService.getActiveDisplay() );
			displayService.getActiveDisplay().close();
		}
	}

	@Test
	void showInBdvRegistersWithPyramidalService() throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			final OmeZarr omeZarr = new OmeZarr( path.toUri(), context, new N5PyramidBackend() );
			BdvHandle bdvHandle = omeZarr.showInBdv();
			assertNotNull( bdvHandle, "BDV should have opened" );

			PyramidalService pyramidalService = context.getService( PyramidalService.class );
			assertEquals( 1, pyramidalService.getPyramidals().size() );

			bdvHandle.close();
			SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the close
			assertEquals( 0, pyramidalService.getPyramidals().size() );
		}
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	void showInImageJOpensSingleResolutionLevelAsImage( PyramidBackend backend ) throws Exception
	{
		String[] singleLevelPaths = {
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr/0",
				"ome/zarr/testdata/2d_testing/2d_dataset_v5.ome.zarr/0"
		};
		try (Context context = new Context())
		{
			DatasetService datasetService = context.getService( DatasetService.class );
			DisplayService displayService = context.getService( DisplayService.class );
			for ( String levelPath : singleLevelPaths )
			{
				Path path = ZarrTestUtils.resourcePath( levelPath );
				AtomicReference< String > capturedError = new AtomicReference<>();
				new OmeZarr( path.toUri(), context, backend ).withErrorHandler( capturedError::set ).showInImageJ();

				assertEquals( 1, datasetService.getDatasets().size(),
						"Single resolution level should open as a one-level dataset: " + levelPath );
				assertNull( capturedError.get(), "Error handler should not have been called for " + levelPath );

				SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the show
				displayService.getActiveDisplay().close();
				assertEquals( 0, datasetService.getDatasets().size() ); // dereferenced again, so the next level starts clean
			}
		}
	}

	/**
	 * A dataset declaring an OME-Zarr version the backend does not support:
	 * without asking, it is reported as an error. Otherwise the user is asked:
	 * declining reads nothing and is no error, and accepting reads it whatever
	 * version it declares.
	 * <p>
	 * N5 only: zarr-java reads 0.6, and cannot parse a version it does not know
	 * even when any version is accepted.
	 */
	@Test
	void unsupportedOmeVersionIsReadOnlyIfTheUserAgrees( @TempDir Path tempDir ) throws Exception
	{
		PyramidBackend backend = new N5PyramidBackend();
		Path v06 = ZarrTestUtils.copyDatasetDeclaringOmeVersion( "ome/zarr/testdata/5d_testing/5d_dataset_v5.ome.zarr",
				tempDir.resolve( "v06.zarr" ), "0.6" );
		try (Context context = new Context())
		{
			AtomicReference< String > capturedError = new AtomicReference<>();
			AtomicReference< String > shownMessage = new AtomicReference<>();
			// The user would agree, but is not asked.
			OmeZarr accepting = new OmeZarr( v06.toUri(), context, backend, null, capturedError::set, message -> {
				shownMessage.set( message );
				return true;
			} );
			OmeZarr notAsking = accepting.withoutAskingToReadAnyway();

			assertNull( notAsking.readPyramidalDataset() );
			assertNull( shownMessage.get(), "The user must not be asked" );
			assertTrue( capturedError.get().contains( "OME-Zarr 0.6" ), "Unexpected error: " + capturedError.get() );

			capturedError.set( null );
			// The user is asked, but declines, so nothing is read and no error is reported.
			OmeZarr declining = new OmeZarr( v06.toUri(), context, backend, null, capturedError::set, message -> {
				shownMessage.set( message );
				return false;
			} );

			assertNull( declining.readPyramidalDataset() );
			assertNull( capturedError.get(), "Declining is a user choice, not an error" );
			assertTrue( shownMessage.get().contains( "OME-Zarr 0.6" ), "Unexpected question: " + shownMessage.get() );

			// The user is asked and accepts, so the dataset is read whatever version it declares.
			PyramidalDataset dataset = accepting.readPyramidalDataset();
			assertNotNull( dataset, "Accepting must read the dataset" );
			assertEquals( 2, dataset.getPyramidContents().numResolutionLevels() );
		}
	}

	/**
	 * A nested Zarr v3 level has no parent multiscales group to state a scale or
	 * unit, so its calibration is a placeholder and the user is asked before it is
	 * shown — declining opens nothing, and is not an error.
	 * <p>
	 * NB: for OME-Zarr v0.4 the code does not support nested multiscales at all, so
	 * only the v0.5 dataset can exercise this.
	 */
	@ParameterizedTest
	@MethodSource( "backends" )
	@SuppressWarnings( "java:S1612" )
	void showInImageJAsksBeforeOpeningUncalibratedImage( PyramidBackend backend ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( "ome/zarr/testdata/single_resolution_testing/nested_multiscale_v5.ome.zarr/sub/0" );
		try (Context context = new Context())
		{
			DatasetService datasetService = context.getService( DatasetService.class );
			DisplayService displayService = context.getService( DisplayService.class );
			AtomicReference< String > capturedError = new AtomicReference<>();
			AtomicReference< String > shownMessage = new AtomicReference<>();

			OmeZarr declining = new OmeZarr( path.toUri(), context, backend, null, capturedError::set,
					message -> {
						shownMessage.set( message );
						return false;
					} );
			assertDoesNotThrow( () -> declining.showInImageJ() );

			assertTrue( datasetService.getDatasets().isEmpty(),
					"Nothing must be opened when the confirmation is declined" );
			assertNull( capturedError.get(), "Declining is a user choice, not an error" );
			assertNotNull( shownMessage.get(), "The user should have been asked" );
			assertTrue( shownMessage.get().contains( "no calibration" ),
					"Unexpected confirmation message: " + shownMessage.get() );

			new OmeZarr( path.toUri(), context, backend, null, capturedError::set, message -> true )
					.showInImageJ();

			assertEquals( 1, datasetService.getDatasets().size(), "Accepting must open the image" );
			PyramidalDataset opened =
					assertInstanceOf( PyramidalDataset.class, context.getService( PyramidalService.class ).getPyramidals().get( 0 ) );
			assertTrue( opened.getPyramidContents().hasPlaceholderCalibration(),
					"The opened image still knows its calibration was made up" );

			SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the show
			displayService.getActiveDisplay().close();
		}
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	@SuppressWarnings( "java:S1612" )
	void showInImageJReportsInvalidImagePaths( PyramidBackend backend ) throws Exception
	{
		// These are chunk files inside an array, not openable OME-Zarr nodes.
		String[] invalidPaths = {
				"ome/zarr/testdata/2d_testing/2d_dataset_v4.ome.zarr/0/0",
				"ome/zarr/testdata/2d_testing/2d_dataset_v5.ome.zarr/0/c/0"
		};
		try (Context context = new Context())
		{
			DatasetService datasetService = context.getService( DatasetService.class );
			for ( String invalidPath : invalidPaths )
			{
				Path path = ZarrTestUtils.resourcePath( invalidPath );
				AtomicReference< String > capturedError = new AtomicReference<>();
				OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend ).withErrorHandler( capturedError::set );

				assertDoesNotThrow( () -> omeZarr.showInImageJ(), "Opening " + invalidPath + " should not throw" );
				assertNotNull( capturedError.get(), "Error handler should have been called for " + invalidPath );
				assertTrue( datasetService.getDatasets().isEmpty(),
						"Nothing must be opened for the non-image path " + invalidPath );
			}
		}
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	@SuppressWarnings( "java:S1612" )
	void showInImageJReportsBioformats2rawCollectionRootAsMultiImage( PyramidBackend backend ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( "ome/zarr/testdata/bioformats2raw_testing/bf2raw_dataset_v5.ome.zarr" );
		try (Context context = new Context())
		{
			AtomicReference< String > capturedError = new AtomicReference<>();
			OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend ).withErrorHandler( capturedError::set );

			assertDoesNotThrow( () -> omeZarr.showInImageJ() );
			assertTrue( context.getService( DatasetService.class ).getDatasets().isEmpty(),
					"Multi-image collection must not be opened as a single multiscale image" );
			assertNotNull( capturedError.get(), "Error handler should have been called for backend " + backend );
			assertTrue( capturedError.get().contains( "multiple images" ),
					"Expected multi-image message from backend, got: " + capturedError.get() );
		}
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	@SuppressWarnings( "java:S1612" )
	void showInImageJOpensBioformats2rawCollectionChild( PyramidBackend backend ) throws Exception
	{
		String[] childPaths = {
				"ome/zarr/testdata/bioformats2raw_testing/bf2raw_dataset_v5.ome.zarr/0",
				"ome/zarr/testdata/bioformats2raw_testing/bf2raw_dataset_v5.ome.zarr/1"
		};
		try (Context context = new Context())
		{
			DatasetService datasetService = context.getService( DatasetService.class );
			DisplayService displayService = context.getService( DisplayService.class );
			for ( String childPath : childPaths )
			{
				Path path = ZarrTestUtils.resourcePath( childPath );
				AtomicReference< String > capturedError = new AtomicReference<>();
				OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend ).withErrorHandler( capturedError::set );

				assertDoesNotThrow( () -> omeZarr.showInImageJ(), "Opening child image " + childPath + " should not throw" );
				assertEquals( 1, datasetService.getDatasets().size(),
						"Child image " + childPath + " should be opened as a multiscale image" );
				assertNull( capturedError.get(),
						"Error handler should not have been called for child " + childPath + ", got: " + capturedError.get() );

				SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the show
				displayService.getActiveDisplay().close();
				assertEquals( 0, datasetService.getDatasets().size() ); // dereferenced again, so the next child starts clean
			}
		}
	}

	/**
	 * No level of {@link #DATASET} is 10 pixels wide or narrower (level 0 is 64,
	 * level 1 is 32), so OmeZarr offers the coarsest level and opens it only when
	 * the confirmation is accepted.
	 */
	@Test
	@SuppressWarnings( "java:S1612" )
	void showInImageJAsksBeforeOpeningLevelWiderThanPreferred() throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			DatasetService datasetService = context.getService( DatasetService.class );
			DisplayService displayService = context.getService( DisplayService.class );
			AtomicReference< String > capturedError = new AtomicReference<>();
			AtomicReference< String > shownMessage = new AtomicReference<>();

			OmeZarr declining = new OmeZarr( path.toUri(), context, new N5PyramidBackend(), 10, capturedError::set,
					message -> {
						shownMessage.set( message );
						return false;
					} );
			assertDoesNotThrow( () -> declining.showInImageJ() );

			assertTrue( datasetService.getDatasets().isEmpty(),
					"Nothing must be opened when the confirmation is declined" );
			assertNull( capturedError.get(), "Declining is a user choice, not an error" );
			assertNotNull( shownMessage.get(), "The user should have been asked" );
			assertTrue( shownMessage.get().contains( "wider than your preferred maximum width" ),
					"Unexpected confirmation message: " + shownMessage.get() );
			assertTrue( shownMessage.get().contains( "2 resolution levels" ),
					"A multi-level dataset should say that no level is narrow enough: " + shownMessage.get() );

			OmeZarr accepting = new OmeZarr( path.toUri(), context, new N5PyramidBackend(), 10, capturedError::set,
					message -> true );
			accepting.showInImageJ();

			assertEquals( 1, datasetService.getDatasets().size(), "Accepting must open the image" );
			PyramidalDataset opened =
					assertInstanceOf( PyramidalDataset.class, context.getService( PyramidalService.class ).getPyramidals().get( 0 ) );
			assertArrayEquals( new long[] { 32, 32, 8, 3, 4 }, opened.getImgPlus().dimensionsAsLongArray(),
					"The coarsest level is the closest match to the preferred width" );

			SwingUtilities.invokeAndWait( () -> {} );
			displayService.getActiveDisplay().close();
		}
	}

	/**
	 * BigDataViewer shows the whole pyramid, so the preferred width — a limit on the
	 * single level an ImageJ window holds — must neither be checked nor asked about.
	 */
	@Test
	void showInBdvIgnoresPreferredWidth() throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			AtomicReference< String > capturedError = new AtomicReference<>();
			OmeZarr omeZarr = new OmeZarr( path.toUri(), context, new N5PyramidBackend(), 10, capturedError::set,
					message -> {
						throw new AssertionError( "BDV must not ask about the preferred width: " + message );
					} );
			BdvHandle bdvHandle = omeZarr.showInBdv();

			assertNull( capturedError.get(), "Opening should not have failed, got: " + capturedError.get() );
			assertNotNull( bdvHandle, "BDV should open regardless of the preferred width" );
			bdvHandle.close();
			SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the close
		}
	}

	/**
	 * A rectangle filled in the ImageJ window lands in the cell images of the shared
	 * {@link PyramidContents}, so BigDataViewer, opened from the same {@link OmeZarr},
	 * renders it too.
	 */
	@ParameterizedTest
	@MethodSource( "backends" )
	void rectangleFilledInImageJIsRenderedInBdv( PyramidBackend backend ) throws Exception
	{
		// channel 0 is never 0 in DATASET (see create_5d.py), so a 0-filled rectangle stands out
		final int x = 10, y = 20, width = 15, height = 8, z = 1, c = 1, t = 1;
		final int FILLED_VALUE = 0;
		// x=64, y=64, z=16, c=3, t=4
		Path path = ZarrTestUtils.resourcePath( DATASET );
		try (Context context = new Context())
		{
			OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend );
			omeZarr.showInImageJ();
			SwingUtilities.invokeAndWait( () -> {} ); // let Swing process the show
			ImagePlus imagePlus = WindowManager.getCurrentImage();
			// check that the opened ImagePlus is a PyramidalDataset
			PyramidalDataset dataset = assertInstanceOf( PyramidalDataset.class,
					context.getService( ConvertService.class ).convert( imagePlus, Dataset.class ) );

			imagePlus.setPosition( c, z, t );
			imagePlus.setRoi( new Roi( x, y, width, height ) );
			imagePlus.getProcessor().setValue( FILLED_VALUE );
			imagePlus.getProcessor().fill( imagePlus.getRoi() );
			imagePlus.setPosition( c, z + 1, t ); // NB: the virtual stack writes a plane back only when leaving it

			BdvHandle bdvHandle = omeZarr.showInBdv();
			PyramidalBdv< ? > pyramidalBdv =
					assertInstanceOf( PyramidalBdv.class, context.getService( PyramidalService.class ).getActivePyramidal() );
			assertSame( dataset.getPyramidContents(), pyramidalBdv.getPyramidContents() );

			ViewerState state = new BasicViewerState( bdvHandle.getViewerPanel().state().snapshot() );
			state.setDisplayMode( DisplayMode.SINGLE ); // channel 2 is green too
			state.setCurrentSource( pyramidalBdv.asSources().get( c - 1 ) ); // zero-based channel index
			state.setCurrentTimepoint( t - 1 ); // zero-based timepoint index
			AffineTransform3D sliceZ = new AffineTransform3D();
			sliceZ.translate( 0, 0, -( z - 1 ) ); // zero-based z index
			state.setViewerTransform( sliceZ );
			BufferedImage frame = render( state, 64, 64 );

			assertEquals( FILLED_VALUE, ARGBType.green( frame.getRGB( x + 2, y + 2 ) ), "inside the rectangle" );
			assertEquals( FILLED_VALUE, ARGBType.green( frame.getRGB( x + width - 2, y + height - 2 ) ), "inside the rectangle" );
			assertNotEquals( FILLED_VALUE, ARGBType.green( frame.getRGB( x - 2, y - 2 ) ), "outside the rectangle" );

			bdvHandle.close();
			SwingUtilities.invokeAndWait( () -> context.getService( DisplayService.class ).getActiveDisplay().close() );
		}
	}

	/**
	 * The label image of an image opens in ImageJ too, in a window of its own behind
	 * the image's and named after both, at the label level as wide as the opened image level: the full
	 * resolution for {@code showInImageJ( 0 )}, the second level for a preferred
	 * width of 64.
	 */
	@ParameterizedTest
	@MethodSource( "backends" )
	void showInImageJOpensLabelImageAtMatchingLevel( PyramidBackend backend ) throws Exception
	{
		Path path = ZarrTestUtils.resourcePath( LABEL_DATASET );
		try (Context context = new Context())
		{
			OmeZarr omeZarr = new OmeZarr( path.toUri(), context, backend );
			showAndWaitForTwoWindows( () -> omeZarr.showInImageJ( 0 ) );
			assertImageAndLabelWindowsThenClose( 128 );
			showAndWaitForTwoWindows( () -> omeZarr.withPreferredMaxWidth( 64 ).showInImageJ() );
			assertImageAndLabelWindowsThenClose( 64 );
		}
	}

	private static void showAndWaitForTwoWindows( final Runnable show ) throws InterruptedException
	{
		final CountDownLatch opened = new CountDownLatch( 2 );
		final ImageListener listener = new ImageListener()
		{
			@Override
			public void imageOpened( final ImagePlus imp )
			{
				opened.countDown();
			}

			@Override
			public void imageClosed( final ImagePlus imp )
			{}

			@Override
			public void imageUpdated( final ImagePlus imp )
			{}
		};
		ImagePlus.addImageListener( listener );
		try
		{
			show.run();
			assertTrue( opened.await( 10, TimeUnit.SECONDS ), "the image and its label image did not open" );
		}
		finally
		{
			ImagePlus.removeImageListener( listener );
		}
	}

	private static void assertImageAndLabelWindowsThenClose( int width ) throws InterruptedException
	{
		assertEquals( 2, WindowManager.getImageCount(), "the image and its one label image" );
		int[] ids = WindowManager.getIDList(); // in the order the windows opened
		ImagePlus labels = WindowManager.getImage( ids[ 0 ] );
		ImagePlus image = WindowManager.getImage( ids[ 1 ] );
		assertTrue( labels.getTitle().startsWith( "raw/labels" ), labels.getTitle() );
		assertTrue( image.getTitle().startsWith( "raw" ), image.getTitle() );
		awaitCurrentImage( image );
		assertSame( image, WindowManager.getCurrentImage(), "the image window is in front" );
		assertEquals( width, image.getWidth() );
		assertEquals( width, labels.getWidth() );
		image.close();
		labels.close();
	}

	private static void awaitCurrentImage( final ImagePlus image ) throws InterruptedException
	{
		final CountDownLatch current = new CountDownLatch( 1 );
		final WindowAdapter listener = new WindowAdapter()
		{
			@Override
			public void windowActivated( final WindowEvent e )
			{
				if ( WindowManager.getCurrentImage() == image )
					current.countDown();
			}
		};
		final ImageWindow window = image.getWindow();
		window.addWindowListener( listener );
		try
		{
			if ( WindowManager.getCurrentImage() != image )
				current.await( 10, TimeUnit.SECONDS );
		}
		finally
		{
			window.removeWindowListener( listener );
		}
	}

	@ParameterizedTest
	@MethodSource( "backends" )
	void showInBdvColorsLabelImageFromItsMetadata( PyramidBackend backend ) throws Exception
	{
		final int[] columnsX = { 24, 64, 104 };
		final int[] rowsY = { 46, 68, 90, 112 };
		final int[][] expectedRgb = {
				{ 0x404040, 0x404040, 0x404040, 0x404040 }, // [128,128,128,128], premultiplied by its alpha
				{ 0xff0000, 0xc00000, 0x800000, 0x400000 },
				{ 0xff9f62, 0x9190ff, 0x5d003f, 0x00ffd6 } }; // Glasbey on dark, entries 9 to 12
		Path path = ZarrTestUtils.resourcePath( LABEL_DATASET );
		try (Context context = new Context())
		{
			BdvHandle bdvHandle = new OmeZarr( path.toUri(), context, backend ).showInBdv();
			ViewerState state = new BasicViewerState( bdvHandle.getViewerPanel().state().snapshot() );
			assertEquals( 2, state.getSources().size(), "the image and its label image" );
			assertEquals( "raw", state.getSources().get( 0 ).getSpimSource().getName() );
			SourceAndConverter< ? > labels = state.getSources().get( 1 );
			assertEquals( "labels", labels.getSpimSource().getName(), "named as in the labels list" );
			assertFalse( state.isSourceActive( labels ), "the label image starts inactive" );

			state.setDisplayMode( DisplayMode.SINGLE );
			state.setCurrentSource( labels );
			state.setViewerTransform( new AffineTransform3D() );
			BufferedImage frame = render( state, 128, 128 );

			for ( int column = 0; column < columnsX.length; column++ )
				for ( int row = 0; row < rowsY.length; row++ )
					assertEquals( Integer.toHexString( expectedRgb[ column ][ row ] ),
							Integer.toHexString( frame.getRGB( columnsX[ column ], rowsY[ row ] ) & 0xffffff ),
							"spot in column " + ( column + 1 ) + ", row " + ( row + 1 ) );
			assertEquals( "404040", Integer.toHexString( frame.getRGB( 21, 3 ) & 0xffffff ), "title of column 1 (label 13)" );
			assertEquals( "ff0000", Integer.toHexString( frame.getRGB( 40, 3 ) & 0xffffff ), "title of column 2 (label 14)" );
			assertEquals( "52cfff", Integer.toHexString( frame.getRGB( 98, 5 ) & 0xffffff ), "title of column 3 (label 17)" );
			assertEquals( 0, frame.getRGB( 0, 0 ) & 0xffffff, "the background (label 0) is transparent" );

			bdvHandle.close();
		}
	}

	/**
	 * With the N5 backend selected, the user is told the reader cannot read
	 * {@code .ozx} and where to switch it.
	 */
	@Test
	void showInImageJReportsZippedArchiveUnsupportedByN5( @TempDir Path tempDir ) throws Exception
	{
		Path archive = ZarrTestUtils.zipDataset( DATASET, tempDir.resolve( "5d.ozx" ) );
		try (Context context = new Context())
		{
			AtomicReference< String > capturedError = new AtomicReference<>();
			OmeZarr omeZarr = new OmeZarr( archive.toUri(), context, new N5PyramidBackend() )
					.withErrorHandler( capturedError::set );

			assertNull( omeZarr.showInImageJ() );
			assertTrue( context.getService( DatasetService.class ).getDatasets().isEmpty(),
					"Nothing must be opened for an archive the backend cannot read" );
			assertNotNull( capturedError.get() );
			assertTrue( capturedError.get().contains( ".ozx" ), capturedError.get() );
			assertTrue( capturedError.get().contains( "zarr-java" ), capturedError.get() );
		}
	}

	/** The same archive opens with the zarr-java backend. */
	@Test
	void showInImageJOpensZippedArchiveWithZarrJava( @TempDir Path tempDir ) throws Exception
	{
		Path archive = ZarrTestUtils.zipDataset( DATASET, tempDir.resolve( "5d.ozx" ) );
		try (Context context = new Context())
		{
			AtomicReference< String > capturedError = new AtomicReference<>();
			PyramidalDataset dataset = new OmeZarr( archive.toUri(), context, new ZarrJavaPyramidBackend() )
					.withErrorHandler( capturedError::set ).showInImageJ();

			assertNull( capturedError.get() );
			assertNotNull( dataset );
			SwingUtilities.invokeAndWait( () -> context.getService( DisplayService.class ).getActiveDisplay().close() );
		}
	}

	/** Renders {@code state} offscreen the way a BigDataViewer window would, without volatile placeholders. */
	private static BufferedImage render( final ViewerState state, final int width, final int height )
	{
		final AtomicReference< BufferedImageRenderResult > rendered = new AtomicReference<>();
		final RenderTarget< BufferedImageRenderResult > target = new RenderTarget< BufferedImageRenderResult >()
		{
			private final BufferedImageRenderResult reusable = new BufferedImageRenderResult();

			@Override
			public BufferedImageRenderResult getReusableRenderResult()
			{
				return reusable;
			}

			@Override
			public BufferedImageRenderResult createRenderResult()
			{
				return new BufferedImageRenderResult();
			}

			@Override
			public void setRenderResult( final BufferedImageRenderResult renderResult )
			{
				rendered.set( renderResult );
			}

			@Override
			public int getWidth()
			{
				return width;
			}

			@Override
			public int getHeight()
			{
				return height;
			}
		};
		final MultiResolutionRenderer renderer = new MultiResolutionRenderer( target, () -> {}, new double[] { 1 }, 0, 1,
				null, false, new CacheControl.Dummy() );
		renderer.requestRepaint();
		renderer.paint( state );
		return rendered.get().getBufferedImage();
	}
}
