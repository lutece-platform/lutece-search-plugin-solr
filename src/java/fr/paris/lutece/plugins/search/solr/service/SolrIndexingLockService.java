/*
 * Copyright (c) 2002-2026, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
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
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.search.solr.service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLock;
import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLockHome;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import fr.paris.lutece.util.sql.TransactionManager;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * The indexing lock shared by the instances of a site, in the table solr_indexing_lock: one run at a time, whether
 * started by the daemon, from the back office or by another plugin, on any instance. A run takes the lock by a
 * guarded UPDATE when it is free or when the heartbeat of its holder is older than the lease, renews the lease while it
 * indexes, and releases the lock at its end, only if it still holds it.
 * <p>
 * Each statement runs outside of any transaction, committed at once: the lock must never be part of the indexing
 * transaction of an indexer. Times are epoch milliseconds of the instances: their clocks must be synchronised (NTP)
 * well within the lease.
 */
@ApplicationScoped
public class SolrIndexingLockService
{
    private static final Logger LOGGER = LogManager.getLogger( );
    /** The name of the lock row */
    public static final String LOCK_NAME = "indexing";
    /** The maximum length of the end of the logs stored in the lock row */
    public static final int LOG_TAIL_LENGTH = 4000;

    private static final String INSTANCE_ID = UUID.randomUUID( ).toString( ).substring( 0, 8 );
    private static final String INSTANCE_NAME = resolveHostName( ) + " (" + INSTANCE_ID + ")";
    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss";

    @Inject
    @ConfigProperty( name = "solr.indexing.lock.lease.seconds", defaultValue = "300" )
    private long _lLeaseSeconds;

    @Inject
    @ConfigProperty( name = "solr.indexing.lock.heartbeat.seconds", defaultValue = "30" )
    private long _lHeartbeatSeconds;

    /**
     * @return the name of this instance in the lock: its host name and an identifier drawn at its start
     */
    public static String getInstanceName( )
    {
        return INSTANCE_NAME;
    }

    private static String resolveHostName( )
    {
        String strHostName = System.getenv( "HOSTNAME" );
        if ( StringUtils.isNotBlank( strHostName ) )
        {
            return strHostName;
        }
        try
        {
            return InetAddress.getLocalHost( ).getHostName( );
        }
        catch( UnknownHostException e )
        {
            return "unknown-host";
        }
    }

    private static Plugin plugin( )
    {
        return PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
    }

    /**
     * @return the lease, in milliseconds: a held lock whose heartbeat is older is abandoned
     */
    public long getLeaseMillis( )
    {
        return Math.max( 1, _lLeaseSeconds ) * 1000L;
    }

    /**
     * @return the minimal interval between two heartbeats, in milliseconds, at most a third of the lease
     */
    public long getHeartbeatMillis( )
    {
        return Math.min( Math.max( 0, _lHeartbeatSeconds ) * 1000L, getLeaseMillis( ) / 3 );
    }

    /**
     * @return the current time, epoch milliseconds
     */
    protected long now( )
    {
        return System.currentTimeMillis( );
    }

    /**
     * Takes the indexing lock for a run, without waiting.
     *
     * @param origin
     *            the origin of the run
     * @param command
     *            the command of the run
     * @return the run holding the lock, or null if another run holds it
     */
    public SolrIndexingRun tryAcquire( SolrIndexingOrigin origin, SolrIndexingCommand command )
    {
        long lNow = now( );
        SolrIndexingRun run = new SolrIndexingRun( origin, command, lNow );
        SolrIndexingLock lock = new SolrIndexingLock( );
        lock.setLockName( LOCK_NAME );
        lock.setOwnerToken( run.getToken( ) );
        lock.setOwnerInstance( INSTANCE_NAME );
        lock.setOrigin( origin.getName( ) );
        lock.setCommand( command.getName( ) );
        lock.setStartedAt( lNow );

        if ( !SolrIndexingLockHome.acquire( lock, lNow - getLeaseMillis( ), plugin( ) ) )
        {
            return null;
        }
        LOGGER.debug( "Solr indexing lock taken by {} for the {} command {}", INSTANCE_NAME, origin.getName( ), command.getName( ) );

        return run;
    }

    /**
     * Renews the lease of a run when the heartbeat interval has elapsed since the last one, and writes the end of its
     * journal in the lock row: the progress page of every instance reads it. A run that finds the lock held by another
     * run is marked as lost and logged as an error: it must stop at its next safe point.
     *
     * @param run
     *            the run
     * @return false if the lock is lost
     */
    public boolean heartbeat( SolrIndexingRun run )
    {
        if ( run.isLost( ) || run.isReleased( ) )
        {
            return !run.isLost( );
        }
        long lNow = now( );
        if ( lNow - run.getLastHeartbeat( ) < getHeartbeatMillis( ) )
        {
            return true;
        }
        if ( TransactionManager.getCurrentTransaction( plugin( ) ) != null )
        {
            // never write the lock in the transaction of an indexer: it would only be visible at its commit
            return true;
        }
        run.setLastHeartbeat( lNow );
        if ( !SolrIndexingLockHome.heartbeat( LOCK_NAME, run.getToken( ), lNow, run.getJournalTail( LOG_TAIL_LENGTH ), plugin( ) ) )
        {
            run.markLost( );
            LOGGER.error( "The solr indexing lock of the {} command {} started on {} is held by another run: its lease expired. This run stops.",
                    run.getOrigin( ).getName( ), run.getCommand( ).getName( ), INSTANCE_NAME );
            return false;
        }
        return true;
    }

    /**
     * Releases the lock of a run, only if the run still holds it, and records the end of the run. Does nothing the
     * second time.
     *
     * @param run
     *            the run
     */
    public void release( SolrIndexingRun run )
    {
        if ( run == null || !run.markReleased( ) )
        {
            return;
        }
        if ( !SolrIndexingLockHome.release( LOCK_NAME, run.getToken( ), now( ), run.getStatus( ), run.getJournalTail( LOG_TAIL_LENGTH ), plugin( ) ) )
        {
            LOGGER.error( "The solr indexing lock of the {} command {} started on {} was held by another run at its end",
                    run.getOrigin( ).getName( ), run.getCommand( ).getName( ), INSTANCE_NAME );
            return;
        }
        LOGGER.debug( "Solr indexing lock released by {} ({} command {}, status {})", INSTANCE_NAME, run.getOrigin( ).getName( ),
                run.getCommand( ).getName( ), run.getStatus( ) );
    }

    /**
     * @return the lock row, or null when no run ever took it
     */
    public SolrIndexingLock getLock( )
    {
        return SolrIndexingLockHome.findByName( LOCK_NAME, plugin( ) );
    }

    /**
     * Tells whether a held lock is abandoned: its heartbeat is older than the lease.
     *
     * @param lock
     *            the lock row
     * @return true if the lock is held and its lease expired
     */
    public boolean isExpired( SolrIndexingLock lock )
    {
        return lock != null && lock.isHeld( ) && lock.getHeartbeatAt( ) < now( ) - getLeaseMillis( );
    }

    /**
     * Describes, in English for the logs, the run holding the lock.
     *
     * @param lock
     *            the lock row
     * @return the description
     */
    public static String describe( SolrIndexingLock lock )
    {
        if ( lock == null || !lock.isHeld( ) )
        {
            return "no indexing in progress";
        }
        return "a " + lock.getCommand( ) + " indexing started by the " + lock.getOrigin( ) + " on " + lock.getOwnerInstance( ) + " since "
                + formatDate( lock.getStartedAt( ) );
    }

    /**
     * Formats a time of the lock.
     *
     * @param lTime
     *            epoch milliseconds
     * @return the date and time, empty for 0
     */
    public static String formatDate( long lTime )
    {
        return ( lTime <= 0 ) ? "" : new SimpleDateFormat( DATE_PATTERN ).format( new Date( lTime ) );
    }
}
