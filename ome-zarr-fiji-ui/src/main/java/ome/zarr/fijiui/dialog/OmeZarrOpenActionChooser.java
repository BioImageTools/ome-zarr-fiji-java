/*-
 * #%L
 * OME-Zarr integration into FIJI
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
package ome.zarr.fijiui.dialog;

import org.scijava.Context;
import org.scijava.InstantiableException;
import org.scijava.plugin.PluginInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.AWTError;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.lang.invoke.MethodHandles;
import java.net.URL;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;

import ome.zarr.fiji.read.OmeZarr;
import ome.zarr.fiji.open.OmeZarrOpener;
import ome.zarr.fiji.open.OmeZarrOpenerService;
import ome.zarr.fijiui.open.OmeZarrOpenActions;

/**
 * Asks the user what to do with an OME-Zarr location that is already known:
 * a modal dialog at the mouse pointer offering one icon button per registered
 * {@link OmeZarrOpener}, plus help. It stays until a button is pressed, ESC is
 * pressed or its title bar's close button is used.
 * <p>
 * The buttons are built from the {@link OmeZarrOpenerService}, so a
 * {@link OmeZarrOpener} contributed by another Fiji plugin appears here next to the
 * built-in ImageJ and BigDataViewer ones, with its own icon and description.
 * <p>
 * It is shown whenever the user configured {@link OmeZarrOpenerService#ASK},
 * independently of how the location arrived — drag-and-drop, a
 * {@code fiji://} link, or clipboard paste all reach it through
 * {@link OmeZarrOpenActions#openWithSettings(java.net.URI, Context)}.
 */
public class OmeZarrOpenActionChooser
{

	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	/** Buttons per row; the number of rows follows the number of openers. */
	private static final int COLUMNS = 3;

	private final OmeZarr omeZarr;

	private final Context context;

	JDialog currentDialog;

	/**
	 * A chooser for {@code omeZarr}, offering the openers registered in
	 * {@code context}.
	 *
	 * @param context the SciJava context the openers are looked up in
	 * @param omeZarr the location the chosen opener will be given
	 */
	public OmeZarrOpenActionChooser( final Context context, final OmeZarr omeZarr )
	{
		this.omeZarr = omeZarr;
		this.context = context;
	}

	/**
	 * Shows the dialog later on the EDT and returns at once, also when called on
	 * the EDT, so the caller is never blocked by the modal dialog.
	 */
	public void showDialog()
	{
		SwingUtilities.invokeLater( this::doShow );
	}

	public void dispose()
	{
		if ( SwingUtilities.isEventDispatchThread() )
			doDispose();
		else
			SwingUtilities.invokeLater( this::doDispose );
	}

	private void doDispose()
	{
		if ( currentDialog != null )
		{
			currentDialog.dispose();
			currentDialog = null;
		}
	}

	private void doShow()
	{
		final Point mouseLocation = getMouseLocation();
		if ( mouseLocation == null )
			return;

		final JDialog dialog = createDialog();
		currentDialog = dialog;
		final JPanel grid = openerGrid( dialog );
		dialog.getContentPane().add( titleLabel( grid.getPreferredSize().width ), BorderLayout.NORTH );
		dialog.getContentPane().add( grid, BorderLayout.CENTER );
		setupCloseOnKeyboard( dialog );
		dialog.pack();
		positionDialog( dialog, mouseLocation );

		dialog.setVisible( true ); // blocks until closed, since the dialog is modal
	}

	/**
	 * The question, above the buttons, wrapped to the width of the button grid,
	 * so a larger font (as on Linux) adds a line instead of being cut off.
	 */
	private static JLabel titleLabel( final int gridWidth )
	{
		final JLabel title = new JLabel( "<html>Choose how to open the OME-Zarr:</html>" );
		final EmptyBorder border = new EmptyBorder( 5, 6, 0, 5 );
		title.setBorder( border );
		final Insets insets = border.getBorderInsets();
		final View html = ( View ) title.getClientProperty( BasicHTML.propertyKey );
		html.setSize( gridWidth - insets.left - ( float ) insets.right, 0 );
		// Only the height counts: the grid alone sets the dialog width, so the text cannot stretch the buttons.
		title.setPreferredSize( new Dimension( 0, ( int ) Math.ceil( html.getPreferredSpan( View.Y_AXIS ) )
				+ insets.top + insets.bottom ) );
		return title;
	}

	/** One button per offered opener, and the help button. */
	private JPanel openerGrid( final JDialog dialog )
	{
		final JPanel panel = new JPanel( new GridLayout( 0, COLUMNS, 5, 5 ) );
		panel.setBorder( new EmptyBorder( 5, 5, 5, 5 ) );
		final OmeZarrOpenerService openerService = openerService();
		if ( openerService == null )
			// A context without the service is a broken classpath; help still works.
			logger.warn( "No OmeZarrOpenerService in the SciJava context, so no opener can be offered." );
		else
			for ( final PluginInfo< OmeZarrOpener > info : openerService.getOpenerInfos() )
				panel.add( openerButton( dialog, openerService, info ) );
		panel.add( helpButton( dialog ) );
		return panel;
	}

	/** The service the openers come from, or {@code null} without a context. */
	private OmeZarrOpenerService openerService()
	{
		return context == null ? null : context.getService( OmeZarrOpenerService.class );
	}

	private JButton openerButton( final JDialog dialog, final OmeZarrOpenerService openerService,
			final PluginInfo< OmeZarrOpener > info )
	{
		final JButton button = new JButton( CreateIcon.getAndResizeIcon( iconUrl( info ) ) );
		button.setToolTipText( openerService.tooltipOf( info, omeZarr ) );
		button.addActionListener( e -> disposeAndRun( dialog, () -> openerService.open( info, omeZarr ) ) );
		return button;
	}

	private JButton helpButton( final JDialog dialog )
	{
		final JButton button = new JButton( CreateIcon.getAndResizeIcon( "help_icon.png" ) );
		button.setToolTipText( "Help about OME-Zarr actions" );
		button.addActionListener( e -> disposeAndRun( dialog, OmeZarrOpenActions::showHelp ) );
		return button;
	}

	/** The opener's own icon, or {@code null} when it declares none or it is unreadable. */
	private URL iconUrl( final PluginInfo< OmeZarrOpener > info )
	{
		try
		{
			return info.getIconURL();
		}
		catch ( final InstantiableException e )
		{
			logger.debug( "Could not resolve the icon of the OME-Zarr opener {}", info.getClassName(), e );
			return null;
		}
	}

	private void disposeAndRun( final JDialog dialog, final Runnable action )
	{
		dialog.dispose();
		new Thread( action ).start();
	}

	private Point getMouseLocation()
	{
		try
		{
			return MouseInfo.getPointerInfo().getLocation();
		}
		catch ( AWTError e )
		{
			logger.warn( "Cannot get mouse pointer info", e );
			return null;
		}
	}

	private JDialog createDialog()
	{
		final JDialog dialog = new JDialog();
		dialog.setTitle( "OME-Zarr" );
		dialog.setModal( true );
		dialog.setResizable( false );
		dialog.setAlwaysOnTop( true );
		dialog.setDefaultCloseOperation( WindowConstants.DISPOSE_ON_CLOSE );
		return dialog;
	}

	private void positionDialog( JDialog dialog, Point mouseLocation )
	{
		Dimension size = dialog.getSize();
		int x = mouseLocation.x - size.width / 2;
		int y = mouseLocation.y - size.height / 2;
		dialog.setLocation( x, y );
	}

	private void setupCloseOnKeyboard( final JDialog dialog )
	{
		dialog.getRootPane().registerKeyboardAction(
				e -> dialog.dispose(),
				KeyStroke.getKeyStroke( "ESCAPE" ),
				JComponent.WHEN_IN_FOCUSED_WINDOW
		);
	}
}
