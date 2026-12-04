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
package ome.zarr;

import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/**
 * Keeps {@link Preferences} in memory for the lifetime of the test JVM. {@link Preferences} finds it through
 * {@code META-INF/services/java.util.prefs.PreferencesFactory} in the shared test resources, so it applies to every
 * test run, from Maven or from the IDE, without a system property.
 * <p>
 * SciJava's {@code DefaultPrefService} writes to the user's real Java preferences, which every Fiji of that user
 * shares. Without this factory, a test saving {@code OmeZarrOpeningSettings} overwrote the developer's Fiji settings,
 * and {@code PrefService.clearAll()} deleted every top-level node of the user's Java preferences, other applications'
 * included.
 */
public class InMemoryPreferencesFactory implements PreferencesFactory
{
	private static final Preferences USER_ROOT = new Node( null, "" );

	private static final Preferences SYSTEM_ROOT = new Node( null, "" );

	@Override
	public Preferences userRoot()
	{
		return USER_ROOT;
	}

	@Override
	public Preferences systemRoot()
	{
		return SYSTEM_ROOT;
	}

	/**
	 * {@link AbstractPreferences} already caches every child it creates and drops it on removal, so a node only
	 * needs to hold its own values.
	 */
	private static class Node extends AbstractPreferences
	{
		private final Map< String, String > values = new HashMap<>();

		Node( final Node parent, final String name )
		{
			super( parent, name );
		}

		@Override
		protected void putSpi( final String key, final String value )
		{
			values.put( key, value );
		}

		@Override
		protected String getSpi( final String key )
		{
			return values.get( key );
		}

		@Override
		protected void removeSpi( final String key )
		{
			values.remove( key );
		}

		@Override
		protected void removeNodeSpi()
		{
			values.clear();
		}

		@Override
		protected String[] keysSpi()
		{
			return values.keySet().toArray( new String[ 0 ] );
		}

		@Override
		protected String[] childrenNamesSpi()
		{
			return new String[ 0 ];
		}

		@Override
		protected AbstractPreferences childSpi( final String name )
		{
			return new Node( this, name );
		}

		@Override
		protected void syncSpi()
		{
			// nothing to sync
		}

		@Override
		protected void flushSpi()
		{
			// nothing to flush
		}
	}
}
