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
package fr.paris.lutece.plugins.search.solr.business.indexinglock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.search.solr.service.SolrPlugin;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.portal.service.util.AppException;
import fr.paris.lutece.test.LuteceTestCase;

/**
 * The indexing lock in the database: one winner among concurrent instances, an abandoned lease taken over, a release or
 * a heartbeat by a run that no longer holds the lock without effect. Each test uses its own lock name: the row is
 * created on demand.
 */
public class SolrIndexingLockBusinessTest extends LuteceTestCase
{
    private static final long LEASE = 300_000L;

    private static Plugin plugin( )
    {
        return PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
    }

    private static SolrIndexingLock lock( String strLockName, String strToken, long lStartedAt )
    {
        SolrIndexingLock lock = new SolrIndexingLock( );
        lock.setLockName( strLockName );
        lock.setOwnerToken( strToken );
        lock.setOwnerInstance( "host-" + strToken );
        lock.setOrigin( "daemon" );
        lock.setCommand( "incremental" );
        lock.setStartedAt( lStartedAt );
        return lock;
    }

    private static String name( )
    {
        return "test." + UUID.randomUUID( ).toString( ).substring( 0, 8 );
    }

    @Test
    public void testConcurrentAcquisitionHasOneWinner( ) throws Exception
    {
        String strLockName = name( );
        int nThreads = 8;
        long lNow = System.currentTimeMillis( );
        CountDownLatch start = new CountDownLatch( 1 );
        ExecutorService executor = Executors.newFixedThreadPool( nThreads );
        List<Future<Boolean>> listResults = new ArrayList<>( );
        try
        {
            for ( int i = 0; i < nThreads; i++ )
            {
                String strToken = "token-" + i;
                Callable<Boolean> attempt = ( ) -> {
                    start.await( );
                    return SolrIndexingLockHome.acquire( lock( strLockName, strToken, lNow ), lNow - LEASE, plugin( ) );
                };
                listResults.add( executor.submit( attempt ) );
            }
            start.countDown( );
            int nWinners = 0;
            for ( Future<Boolean> result : listResults )
            {
                if ( result.get( 30, TimeUnit.SECONDS ) )
                {
                    nWinners++;
                }
            }
            assertEquals( 1, nWinners, "exactly one instance takes the lock" );
        }
        finally
        {
            executor.shutdownNow( );
        }
        SolrIndexingLock stored = SolrIndexingLockHome.findByName( strLockName, plugin( ) );
        assertTrue( stored.isHeld( ) );
        assertTrue( stored.getOwnerToken( ).startsWith( "token-" ) );
        assertEquals( "host-" + stored.getOwnerToken( ), stored.getOwnerInstance( ) );
    }

    @Test
    public void testRowThatCannotBeCreatedIsAnError( )
    {
        assertThrows( AppException.class, ( ) -> SolrIndexingLockHome.acquire( lock( null, "A", 1_000_000L ), 1_000_000L - LEASE, plugin( ) ) );
    }

    @Test
    public void testHeldLockRefusedUntilItsLeaseExpires( )
    {
        String strLockName = name( );
        long lStart = 1_000_000L;

        assertTrue( SolrIndexingLockHome.acquire( lock( strLockName, "A", lStart ), lStart - LEASE, plugin( ) ) );
        assertFalse( SolrIndexingLockHome.acquire( lock( strLockName, "B", lStart + 1000 ), lStart + 1000 - LEASE, plugin( ) ),
                "held, heartbeat within the lease" );

        // A renews its lease
        assertTrue( SolrIndexingLockHome.heartbeat( strLockName, "A", lStart + LEASE, null, plugin( ) ) );
        assertFalse( SolrIndexingLockHome.acquire( lock( strLockName, "B", lStart + LEASE + 1000 ), lStart + 1000, plugin( ) ),
                "the heartbeat renewed the lease" );

        // A stops beating: B takes over once the lease is over
        long lLater = lStart + 3 * LEASE;
        assertTrue( SolrIndexingLockHome.acquire( lock( strLockName, "B", lLater ), lLater - LEASE, plugin( ) ), "abandoned lease taken over" );
        SolrIndexingLock stored = SolrIndexingLockHome.findByName( strLockName, plugin( ) );
        assertEquals( "B", stored.getOwnerToken( ) );
        assertEquals( lLater, stored.getStartedAt( ) );
        assertEquals( lLater, stored.getHeartbeatAt( ) );

        // A, back, cannot beat nor release the lock of B
        assertFalse( SolrIndexingLockHome.heartbeat( strLockName, "A", lLater + 10, "logs of A", plugin( ) ) );
        assertFalse( SolrIndexingLockHome.release( strLockName, "A", lLater + 20, "OK", "logs of A", plugin( ) ) );
        stored = SolrIndexingLockHome.findByName( strLockName, plugin( ) );
        assertEquals( "B", stored.getOwnerToken( ) );
        assertEquals( lLater, stored.getHeartbeatAt( ) );
        assertNull( stored.getLogTail( ) );
    }

    @Test
    public void testReleaseByOwnerFreesTheLockAndKeepsTheLastRun( )
    {
        String strLockName = name( );
        long lStart = 2_000_000L;

        assertTrue( SolrIndexingLockHome.acquire( lock( strLockName, "A", lStart ), lStart - LEASE, plugin( ) ) );
        assertFalse( SolrIndexingLockHome.release( strLockName, "B", lStart + 5, "OK", "x", plugin( ) ), "not the owner" );
        assertTrue( SolrIndexingLockHome.findByName( strLockName, plugin( ) ).isHeld( ) );

        assertTrue( SolrIndexingLockHome.release( strLockName, "A", lStart + 10, "ERROR", "end of the logs", plugin( ) ) );
        assertFalse( SolrIndexingLockHome.release( strLockName, "A", lStart + 20, "OK", "again", plugin( ) ), "released once" );

        SolrIndexingLock stored = SolrIndexingLockHome.findByName( strLockName, plugin( ) );
        assertFalse( stored.isHeld( ) );
        assertEquals( "host-A", stored.getOwnerInstance( ) );
        assertEquals( "daemon", stored.getOrigin( ) );
        assertEquals( "incremental", stored.getCommand( ) );
        assertEquals( lStart, stored.getStartedAt( ) );
        assertEquals( lStart + 10, stored.getEndedAt( ) );
        assertEquals( "ERROR", stored.getLastStatus( ) );
        assertEquals( "end of the logs", stored.getLogTail( ) );

        assertTrue( SolrIndexingLockHome.acquire( lock( strLockName, "C", lStart + 30 ), lStart + 30 - LEASE, plugin( ) ), "free again" );
        assertNull( SolrIndexingLockHome.findByName( strLockName, plugin( ) ).getLogTail( ), "a new run starts a new journal" );
    }
}
