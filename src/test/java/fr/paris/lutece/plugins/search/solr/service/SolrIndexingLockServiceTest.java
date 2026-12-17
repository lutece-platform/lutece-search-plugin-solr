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

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerAction;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerActionHome;
import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLock;
import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLockHome;
import fr.paris.lutece.plugins.search.solr.indexer.SolrIndexerService;
import fr.paris.lutece.plugins.search.solr.service.daemon.SolrIndexerDaemon;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.test.LuteceTestCase;
import jakarta.enterprise.inject.spi.CDI;

/**
 * The indexing lock shared by the daemon and the manual indexing: a held lock skips the daemon turn and refuses the
 * calls of other plugins, without calling Solr; a lost lease stops the run; the journal belongs to the run.
 */
public class SolrIndexingLockServiceTest extends LuteceTestCase
{
    private SolrIndexingLockService _service;

    @BeforeEach
    public void freeTheLock( )
    {
        SolrIndexingLockTestUtil.free( );
        _service = CDI.current( ).select( SolrIndexingLockService.class ).get( );
    }

    @AfterEach
    public void freeTheLockAfter( )
    {
        SolrIndexingLockTestUtil.free( );
    }

    @Test
    public void testOneRunAtATime( )
    {
        SolrIndexingRun run = _service.tryAcquire( SolrIndexingOrigin.MANUAL, SolrIndexingCommand.TOTAL );
        assertNotNull( run );
        assertNull( _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.INCREMENTAL ), "the daemon waits for its next turn" );

        SolrIndexingLock lock = _service.getLock( );
        assertEquals( run.getToken( ), lock.getOwnerToken( ) );
        assertEquals( SolrIndexingLockService.getInstanceName( ), lock.getOwnerInstance( ) );
        assertEquals( "manual", lock.getOrigin( ) );
        assertEquals( "total", lock.getCommand( ) );
        assertFalse( _service.isExpired( lock ) );

        run.getJournal( ).append( "indexed" );
        _service.release( run );
        _service.release( run );

        lock = _service.getLock( );
        assertFalse( lock.isHeld( ) );
        assertEquals( SolrIndexingRun.STATUS_OK, lock.getLastStatus( ) );
        assertEquals( "indexed", lock.getLogTail( ) );
        assertNotNull( _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.INCREMENTAL ), "free again" );
    }

    @Test
    public void testExpiredLeaseTakenOver( )
    {
        SolrIndexingRun abandoned = _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.INCREMENTAL );
        assertNotNull( abandoned );
        // its instance stopped long ago: its last heartbeat is older than the lease
        long lOld = System.currentTimeMillis( ) - 2 * _service.getLeaseMillis( );
        SolrIndexingLockHome.heartbeat( SolrIndexingLockService.LOCK_NAME, abandoned.getToken( ), lOld, null,
                PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ) );
        assertTrue( _service.isExpired( _service.getLock( ) ) );

        SolrIndexingRun run = _service.tryAcquire( SolrIndexingOrigin.MANUAL, SolrIndexingCommand.TOTAL );
        assertNotNull( run, "the abandoned lease is taken over" );
        assertEquals( run.getToken( ), _service.getLock( ).getOwnerToken( ) );

        // the former holder, back, releases nothing
        _service.release( abandoned );
        assertEquals( run.getToken( ), _service.getLock( ).getOwnerToken( ) );
    }

    @Test
    public void testHeartbeatOfALostLockStopsTheRun( )
    {
        SolrIndexingRun run = _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.TOTAL );
        assertTrue( _service.heartbeat( run ), "within the heartbeat interval: nothing written" );

        // another instance took the lock over
        SolrIndexingLock other = new SolrIndexingLock( );
        other.setLockName( SolrIndexingLockService.LOCK_NAME );
        other.setOwnerToken( "other" );
        other.setOwnerInstance( "other-host (12345678)" );
        other.setOrigin( "daemon" );
        other.setCommand( "total" );
        other.setStartedAt( System.currentTimeMillis( ) );
        assertTrue( SolrIndexingLockHome.acquire( other, Long.MAX_VALUE, PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ) ) );

        run.setLastHeartbeat( 0 );
        assertFalse( _service.heartbeat( run ) );
        assertTrue( run.isLost( ) );
        assertThrows( IllegalStateException.class, run::checkNotLost );
        assertEquals( SolrIndexingRun.STATUS_LOST, run.getStatus( ) );

        _service.release( run );
        assertEquals( "other", _service.getLock( ).getOwnerToken( ), "the lock of the other run is kept" );
    }

    @Test
    public void testDaemonSkipsItsTurnWhenLockedAndKeepsThePendingActions( )
    {
        SolrIndexerAction action = new SolrIndexerAction( );
        action.setIdDocument( "42" );
        action.setIdTask( 1 );
        action.setTypeResource( "TEST_RESOURCE" );
        action.setIdPortlet( 0 );
        int nIdAction = SolrIndexerActionHome.create( action, PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ) );
        try
        {
            SolrIndexingRun manual = _service.tryAcquire( SolrIndexingOrigin.MANUAL, SolrIndexingCommand.TOTAL );
            assertNotNull( manual );

            SolrIndexerDaemon daemon = new SolrIndexerDaemon( );
            daemon.run( );

            assertTrue( daemon.getLastRunLogs( ).startsWith( "Turn skipped" ), daemon.getLastRunLogs( ) );
            assertTrue( daemon.getLastRunLogs( ).contains( "manual" ), daemon.getLastRunLogs( ) );
            assertEquals( manual.getToken( ), _service.getLock( ).getOwnerToken( ), "the lock of the manual run is kept" );
            List<SolrIndexerAction> listPending = SolrIndexerActionHome.getList( PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ) );
            assertTrue( listPending.stream( ).anyMatch( a -> a.getIdAction( ) == nIdAction ), "the pending action waits for the next turn" );
        }
        finally
        {
            SolrIndexerActionHome.remove( nIdAction, PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ) );
        }
    }

    @Test
    public void testOtherPluginsRefusedWhileAnIndexingRuns( )
    {
        SolrIndexingRun daemon = _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.INCREMENTAL );
        assertNotNull( daemon );

        String strLogs = SolrIndexerService.processIndexing( true );
        assertTrue( strLogs.startsWith( "Solr indexing not started" ), strLogs );
        assertTrue( strLogs.contains( SolrIndexingLockService.getInstanceName( ) ), strLogs );
        assertTrue( SolrIndexerService.processDel( ).startsWith( "Solr indexing not started" ) );
        assertEquals( daemon.getToken( ), _service.getLock( ).getOwnerToken( ) );
        assertNull( SolrIndexerService.getSbLogs( ), "no journal outside of a run" );
    }

    @Test
    public void testHeartbeatWritesTheEndOfTheJournalForTheOtherInstances( )
    {
        SolrIndexingRun run = _service.tryAcquire( SolrIndexingOrigin.DAEMON, SolrIndexingCommand.TOTAL );
        run.getJournal( ).append( "Indexer : SolrPageIndexer\r\n" );
        run.setLastHeartbeat( 0 );
        assertTrue( _service.heartbeat( run ) );
        assertEquals( "Indexer : SolrPageIndexer\r\n", _service.getLock( ).getLogTail( ) );

        StringBuilder sbLong = new StringBuilder( );
        for ( int i = 0; i < 1000; i++ )
        {
            sbLong.append( "line " ).append( i ).append( '\n' );
        }
        run.getJournal( ).append( sbLong );
        run.setLastHeartbeat( 0 );
        assertTrue( _service.heartbeat( run ) );
        String strTail = _service.getLock( ).getLogTail( );
        assertEquals( SolrIndexingLockService.LOG_TAIL_LENGTH, strTail.length( ), "bounded" );
        assertTrue( strTail.endsWith( "line 999\n" ), "the end of the journal is kept" );
    }
}
