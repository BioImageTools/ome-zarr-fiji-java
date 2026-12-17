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
package ome.zarr.fijiui.open.options;

import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.util.NoSuchElementException;
import java.util.function.Consumer;

import org.scijava.Context;
import org.scijava.prefs.PrefService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ome.zarr.fijiui.open.openers.ImageJPreferredResolutionOpener;
import ome.zarr.fiji.open.OmeZarrOpener;
import ome.zarr.fiji.open.OmeZarrOpenerService;
import ome.zarr.fiji.read.OmeZarr;

/**
 * The user's OME-Zarr opening preferences: which {@link OmeZarrOpener} to use, up
 * to which width to open in ImageJ, which library to read with, and which AWS
 * profile to read S3 with.
 * <p>
 * The opener is stored as its plugin name rather than as a fixed set of
 * choices, so a plugin that registers its own {@link OmeZarrOpener} can be selected
 * here like the built-in ones.
 * <p>
 * The constructors take the settings that every open needs (opener, preferred
 * width, backend). Settings that only some opens need, currently the AWS
 * profile for S3, are set afterwards with a setter.
 */
public class OmeZarrOpeningSettings
{
	private static final Logger logger = LoggerFactory.getLogger( MethodHandles.lookup().lookupClass() );

	/**
	 * The default max width (in Pixels) for the
	 * {@link ImageJPreferredResolutionOpener}. This is used if the user has not set
	 * a custom width in the preferences.
	 */
	public static final int DEFAULT_PREFERRED_WIDTH = 1000;

	public static final OmeZarrBackend DEFAULT_BACKEND = OmeZarrBackend.ZARR_JAVA;

	/**
	 * The chosen opener's plugin name, {@link OmeZarrOpenerService#ASK}, or
	 * {@code null} when the user never made a choice.
	 */
	private String openerName;

	private int preferredMaxWidth;

	private OmeZarrBackend backend;

	/** A profile name from {@code ~/.aws/config}, or {@code null} for the AWS SDK default. */
	private String awsProfile;

	private static final String ZARR_OPEN_BEHAVIOR_SETTING_NAME = "ZarrOpenBehavior";

	private static final String ZARR_PREFERRED_WIDTH_SETTING_NAME = "ZarrPreferredWidth";

	private static final String ZARR_BACKEND_SETTING_NAME = "OmeZarrBackend";

	private static final String AWS_PROFILE_SETTING_NAME = "AwsProfile";

	public OmeZarrOpeningSettings()
	{
		this( null, DEFAULT_PREFERRED_WIDTH, DEFAULT_BACKEND );
	}

	public OmeZarrOpeningSettings( final String openerName, final int preferredMaxWidth )
	{
		this( openerName, preferredMaxWidth, DEFAULT_BACKEND );
	}

	public OmeZarrOpeningSettings( final String openerName, final int preferredMaxWidth, final OmeZarrBackend backend )
	{
		this.openerName = openerName;
		this.preferredMaxWidth = preferredMaxWidth;
		this.backend = backend;
	}

	/**
	 * The opener the user picked.
	 *
	 * @return the {@link OmeZarrOpener} plugin name, {@link OmeZarrOpenerService#ASK}, or
	 *   {@code null} when nothing was ever configured — in which case
	 *   {@link OmeZarrOpenerService#effectiveOpenerName(String)} decides
	 */
	public String getOpenerName()
	{
		return openerName;
	}

	/**
	 * Sets the opener to use.
	 *
	 * @param openerName a {@link OmeZarrOpener} plugin name, or
	 *   {@link OmeZarrOpenerService#ASK} to be prompted every time
	 */
	public void setOpenerName( final String openerName )
	{
		this.openerName = openerName;
	}

	/**
	 * Gets the preferred width (in Pixels) for the
	 * {@link ImageJPreferredResolutionOpener}.
	 *
	 * @return the preferred maximum width in pixels
	 */
	public int getPreferredMaxWidth()
	{
		return preferredMaxWidth;
	}

	/**
	 * Sets the preferred width (in Pixels) for the
	 * {@link ImageJPreferredResolutionOpener}.
	 *
	 * @param preferredMaxWidth the preferred maximum width in pixels
	 */
	public void setPreferredMaxWidth( final int preferredMaxWidth )
	{
		this.preferredMaxWidth = preferredMaxWidth;
	}

	/**
	 * Gets the Zarr backend used to decode (encode) datasets.
	 * <p>
	 * This is the configured backend, or {@link OmeZarrBackend#N5} when the configured one is not
	 * {@link OmeZarrBackend#isAvailable() installed}. The configured one is still what gets saved, so it applies
	 * again once it is installed.
	 *
	 * @return the backend datasets are read with
	 */
	public OmeZarrBackend getBackend()
	{
		return backend.effective();
	}

	/**
	 * Sets the Zarr backend used to decode (encode) datasets.
	 *
	 * @param backend the backend to use
	 */
	public void setBackend( final OmeZarrBackend backend )
	{
		this.backend = backend;
	}

	/**
	 * Gets the AWS profile used for {@code s3:} URIs and for {@code http(s):} URLs of
	 * private S3 buckets.
	 *
	 * @return a profile name from {@code ~/.aws/config}, or {@code null} for the
	 *   AWS SDK default ({@code AWS_PROFILE}, else {@code default})
	 */
	public String getAwsProfile()
	{
		return awsProfile;
	}

	/**
	 * Sets the AWS profile used for {@code s3:} URIs and for {@code http(s):} URLs of
	 * private S3 buckets.
	 *
	 * @param awsProfile a profile name; {@code null} or blank for the AWS SDK default
	 */
	public void setAwsProfile( final String awsProfile )
	{
		this.awsProfile = awsProfile == null || awsProfile.trim().isEmpty() ? null : awsProfile.trim();
	}

	/**
	 * Creates an {@link OmeZarr} for {@code uri} that will read with the configured backend and AWS profile.
	 * It also carries the configured preferred width, which picks the resolution level when the caller later calls
	 * {@link OmeZarr#showInImageJ()} or {@link OmeZarr#readPyramidalDataset()}. The configured opener is ignored:
	 * the caller decides what to do with the resulting {@link OmeZarr}.
	 * <p>
	 * Shows no dialog itself. Interactive callers should check {@link #isConfiguredBackendAvailable()} and tell
	 * the user about a fallback backend themselves. The returned {@link OmeZarr} asks before reading a dataset
	 * whose OME-Zarr version the backend does not support. Unattended callers turn that off with
	 * {@link OmeZarr#withoutAskingToReadAnyway()}.
	 *
	 * @param uri the OME-Zarr location to read
	 * @param context the SciJava context used for display and services
	 * @param errorHandler receives a user-facing message when opening fails
	 * @return a new {@link OmeZarr}, not yet read
	 */
	public OmeZarr createOmeZarr( final URI uri, final Context context, final Consumer< String > errorHandler )
	{
		return new OmeZarr( uri, context, backend.create( awsProfile ) )
				.withBackendSuggestion( version -> {
					final OmeZarrBackend alternative = backend.findAlternativeForOmeVersion( version );
					return alternative == null ? null : alternative.getDescription();
				} )
				.withPreferredMaxWidth( preferredMaxWidth )
				.withErrorHandler( errorHandler );
	}

	/**
	 * Whether the configured backend is installed. If not, {@link #getBackend()} returns the fallback.
	 *
	 * @return {@code false} if datasets are read with a fallback instead of the configured backend
	 */
	public boolean isConfiguredBackendAvailable()
	{
		return backend.isAvailable();
	}

	/**
	 * Loads and returns the settings from the provided preference store.
	 *
	 * @param prefs If {@code null} is provided, default settings values from this class are used and returned.
	 * @return the settings from the provided preference store, or default values if {@code prefs} is {@code null} or if the provided preference store does not contain any information about the default settings.
	 */
	public static OmeZarrOpeningSettings loadSettingsFromPreferences( final PrefService prefs )
	{
		final String openerName = prefs == null ? null
				: prefs.get( OmeZarrOpeningSettings.class, ZARR_OPEN_BEHAVIOR_SETTING_NAME, null );
		int preferredWidth = prefs == null ? DEFAULT_PREFERRED_WIDTH
				: prefs.getInt( OmeZarrOpeningSettings.class, ZARR_PREFERRED_WIDTH_SETTING_NAME, DEFAULT_PREFERRED_WIDTH );
		OmeZarrBackend backend;
		try
		{
			backend = prefs == null ? DEFAULT_BACKEND : OmeZarrBackend.getByName(
					prefs.get( OmeZarrOpeningSettings.class, ZARR_BACKEND_SETTING_NAME, DEFAULT_BACKEND.name() ) );
		}
		catch ( NoSuchElementException e )
		{
			backend = DEFAULT_BACKEND;
		}
		final OmeZarrOpeningSettings settings = new OmeZarrOpeningSettings( openerName, preferredWidth, backend );
		if ( prefs != null )
			settings.setAwsProfile( prefs.get( OmeZarrOpeningSettings.class, AWS_PROFILE_SETTING_NAME, null ) );
		logger.debug( "Loaded OME-Zarr opener: {}", openerName );
		logger.debug( "Loaded OME-Zarr preferred width: {}", preferredWidth );
		logger.debug( "Loaded OME-Zarr default backend: {}", backend );
		logger.debug( "Loaded OME-Zarr AWS profile: {}", settings.getAwsProfile() );
		return settings;
	}

	/**
	 * Saves the setting to the user preferences.<br>
	 *
	 * @param prefs A handle to the {@link PrefService}. If {@code null} is provided, no other default place to keep the preferences is assumed, and the function thus saves nothing and silently finishes.
	 */
	public void saveSettingsToPreferences( final PrefService prefs )
	{
		if ( prefs == null )
			return;
		if ( openerName != null )
			prefs.put( OmeZarrOpeningSettings.class, ZARR_OPEN_BEHAVIOR_SETTING_NAME, openerName );
		prefs.put( OmeZarrOpeningSettings.class, ZARR_PREFERRED_WIDTH_SETTING_NAME, getPreferredMaxWidth() );
		prefs.put( OmeZarrOpeningSettings.class, ZARR_BACKEND_SETTING_NAME, backend.name() );
		prefs.put( OmeZarrOpeningSettings.class, AWS_PROFILE_SETTING_NAME, awsProfile == null ? "" : awsProfile );
		logger.debug( "Saved OME-Zarr opener to preferences: {}", openerName );
		logger.debug( "Saved OME-Zarr preferred width to preferences: {}", getPreferredMaxWidth() );
		logger.debug( "Saved OME-Zarr backend to preferences: {}", backend );
		logger.debug( "Saved OME-Zarr AWS profile to preferences: {}", awsProfile );
	}

	@Override
	public String toString()
	{
		return "OmeZarrOpeningSettings{openerName=" + openerName
				+ ", preferredMaxWidth=" + preferredMaxWidth
				+ ", backend=" + backend
				+ ", awsProfile=" + awsProfile + "}";
	}
}
