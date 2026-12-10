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
package ome.zarr.fijiui.plugin.command.settings;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.scijava.ItemVisibility;
import org.scijava.command.Command;
import org.scijava.command.DynamicCommand;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;
import org.scijava.plugin.PluginInfo;
import org.scijava.prefs.PrefService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ome.zarr.fiji.open.OmeZarrOpener;
import ome.zarr.fiji.open.OmeZarrOpenerService;
import ome.zarr.fijiui.open.options.OmeZarrOpeningSettings;
import ome.zarr.fijiui.open.options.OmeZarrBackend;

/**
 * A FIJI/ImageJ command to select what to do when an OME-Zarr image is Drag &amp; Dropped into Fiji.
 * <p>
 * The list of choices is not fixed: the "ask me" entry that opens the selection
 * dialog, which is the default, then one entry per registered {@link OmeZarrOpener},
 * including those contributed by other Fiji plugins.
 */
@Plugin( type = Command.class, menuPath = "Plugins > OME-Zarr > Settings > Opening Behavior Settings", initializer = "init" )
public class OpeningBehaviorSettings extends DynamicCommand
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	private static final Integer WIDTH = 20;

	/** The choice that stands for {@link OmeZarrOpenerService#ASK} rather than for an opener. */
	static final String ASK_LABEL = "Ask me every time";

	@SuppressWarnings( "all" )
	@Parameter
	private PrefService prefService;

	@SuppressWarnings( "all" )
	@Parameter
	private OmeZarrOpenerService openerService;

	@SuppressWarnings( "all" )
	@Parameter( visibility = ItemVisibility.MESSAGE, required = false, persist = false )
	private String infoMessage = "<html>"
			+ "<body width=" + WIDTH + "cm align=left>"
			+ "Configure the behavior when OME-Zarr datasets are drag & dropped or copy & pasted into Fiji.<br>"
			+ "Choose a default opening behavior, optionally limit the matching resolution (ImageJ only) and choose the reader backend library."
			+ "</body>"
			+ "</html>";

	@SuppressWarnings( "all" )
	@Parameter( label = "Default opening behavior", description = "Choose the opening behavior if you drag & drop local OME-Zarr folders or copy & paste OME-Zarr paths (local/remote) into Fiji", initializer = "initOpenerChoices" )
	private String defaultOpener;

	@SuppressWarnings( "all" )
	@Parameter( label = "Maximum width (pixels) for 'matching resolution'" )
	private int preferredWidth;

	@SuppressWarnings( "all" )
	@Parameter( visibility = ItemVisibility.MESSAGE, required = false, persist = false )
	private String preferredWidthInfo = "<html>"
			+ "<body width=" + WIDTH + "cm align=left>"
			+ "For the 'matching resolution' behavior, set a maximum width.<br>"
			+ "Fiji will open the highest available resolution whose width is at or below this value.<br>"
			+ "If no such resolution exists, Fiji asks whether to open the smallest one anyway."
			+ "</body>"
			+ "</html>";

	@SuppressWarnings( "all" )
	@Parameter( label = "Reader backend", description = "Choose which library is used to read OME-Zarr datasets", initializer = "initOmeZarrBackends" )
	private String readerBackend;

	@SuppressWarnings( "all" )
	@Parameter( visibility = ItemVisibility.MESSAGE, required = false, persist = false )
	private String readerBackendInfo = "<html>"
			+ "<body width=" + WIDTH + "cm align=left>"
			+ "N5 supports OME-Zarr " + omeVersions( OmeZarrBackend.N5 ) + ".<br>"
			+ ( OmeZarrBackend.ZARR_JAVA.isAvailable()
					? "zarr-java supports OME-Zarr " + omeVersions( OmeZarrBackend.ZARR_JAVA ) + "."
					: "<b>zarr-java is not installed.</b> To use it, enable the OME-Zarr update site under "
							+ "Help &gt; Update... &gt; Manage Update Sites." )
			+ "</body>"
			+ "</html>";

	private OmeZarrOpeningSettings settings;

	/** Shown choice to the opener name (or {@link OmeZarrOpenerService#ASK}) it stands for. */
	private Map< String, String > choices;

	@Override
	public void run()
	{
		final String openerName = choices().get( defaultOpener );
		if ( openerName == null )
			logger.warn( "Unknown opening behavior '{}', keeping the previous one.", defaultOpener );
		else
			settings.setOpenerName( openerName );
		settings.setPreferredMaxWidth( preferredWidth );
		settings.setBackend( OmeZarrBackend.getByDescription( readerBackend ) );
		logger.debug( "Now saving OME-Zarr settings to user preferences. Opener: {}, preferredWidth: {}, readerBackend: {}",
				settings.getOpenerName(), preferredWidth, settings.getBackend() );
		settings.saveSettingsToPreferences( prefService );
	}

	@SuppressWarnings( "unused" )
	private void init()
	{
		settings = OmeZarrOpeningSettings.loadSettingsFromPreferences( prefService );
		defaultOpener = choiceFor( openerService.effectiveOpenerName( settings.getOpenerName() ) );
		preferredWidth = settings.getPreferredMaxWidth();
		readerBackend = settings.getBackend().getDescription();
	}

	@SuppressWarnings( "unused" )
	private void initOpenerChoices()
	{
		getInfo().getMutableInput( "defaultOpener", String.class ).setChoices( new ArrayList<>( choices().keySet() ) );
	}

	@SuppressWarnings( "unused" )
	private void initOmeZarrBackends()
	{
		getInfo().getMutableInput( "readerBackend", String.class )
				.setChoices( backendDescriptions( Arrays.stream( OmeZarrBackend.values() )
						.filter( OmeZarrBackend::isAvailable ).toArray( OmeZarrBackend[]::new ) ) );
	}

	/**
	 * The choices to offer, "ask me" first and then the openers in priority order,
	 * mapped to what each one means. Two
	 * openers from different jars may well carry the same label, so a repeated one
	 * is disambiguated by its name.
	 */
	private Map< String, String > choices()
	{
		if ( choices == null )
			choices = openerChoices( openerService.getOpenerInfos() );
		return choices;
	}

	/**
	 * The choice standing for {@code openerName} or "ask me" when no opener is registered at all.
	 */
	private String choiceFor( final String openerName )
	{
		final String choice = registeredChoiceFor( openerName );
		if ( choice != null )
			return choice;
		final String defaultChoice = registeredChoiceFor( openerService.effectiveOpenerName( null ) );
		final String fallback = defaultChoice != null ? defaultChoice : ASK_LABEL;
		logger.debug( "The configured opener '{}' is not installed, offering '{}' instead.", openerName, fallback );
		return fallback;
	}

	/** The choice standing for {@code openerName}, or {@code null} if there is none. */
	private String registeredChoiceFor( final String openerName )
	{
		for ( final Map.Entry< String, String > choice : choices().entrySet() )
			if ( choice.getValue().equals( openerName ) )
				return choice.getKey();
		return null;
	}

	static Map< String, String > openerChoices( final List< PluginInfo< OmeZarrOpener > > infos )
	{
		final Map< String, String > choices = new LinkedHashMap<>();
		choices.put( ASK_LABEL, OmeZarrOpenerService.ASK );
		for ( final PluginInfo< OmeZarrOpener > info : infos )
		{
			final String name = OmeZarrOpenerService.nameOf( info );
			final String label = OmeZarrOpenerService.labelOf( info );
			choices.put( choices.containsKey( label ) ? label + " [" + name + "]" : label, name );
		}
		return choices;
	}

	static List< String > backendDescriptions( final OmeZarrBackend[] values )
	{
		return Arrays.stream( values ).map( OmeZarrBackend::getDescription ).collect( Collectors.toList() );
	}

	/** The OME-Zarr versions {@code backend} reads, e.g. "0.4, 0.5, 0.6". */
	private static String omeVersions( final OmeZarrBackend backend )
	{
		return String.join( ", ", new TreeSet<>( backend.create().supportedOmeVersions() ) );
	}
}
