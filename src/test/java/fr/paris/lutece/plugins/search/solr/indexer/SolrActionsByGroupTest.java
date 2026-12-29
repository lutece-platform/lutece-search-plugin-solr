/*
 * Copyright (c) 2002-2021, City of Paris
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
package fr.paris.lutece.plugins.search.solr.indexer;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.solr.client.solrj.SolrServerException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerAction;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerActionHome;
import fr.paris.lutece.plugins.search.solr.service.SolrPlugin;
import fr.paris.lutece.portal.business.indexeraction.IndexerAction;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.test.LuteceTestCase;

/**
 * The incremental indexing commits once for a group of actions, and an action leaves the table only after the commit that covers it
 */
public class SolrActionsByGroupTest extends LuteceTestCase
{
    private static final Runnable LOCK_HELD = ( ) -> {
    };

    private final List<SolrIndexerAction> _listActions = new ArrayList<>( );
    private int _nCommits;
    private StringBuilder _sbLogs = new StringBuilder( );

    private static Plugin solr( )
    {
        return PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
    }

    private void createActions( int nActions )
    {
        for ( int i = 0; i < nActions; i++ )
        {
            createAction( String.valueOf( i ), IndexerAction.TASK_MODIFY );
        }
    }

    private SolrIndexerAction createAction( String strIdDocument, int nIdTask )
    {
        SolrIndexerAction action = new SolrIndexerAction( );
        action.setIdDocument( strIdDocument );
        action.setIdPortlet( -1 );
        action.setIdTask( nIdTask );
        action.setTypeResource( "GROUP" );
        SolrIndexerAction created = SolrIndexerActionHome.findByPrimaryKey( SolrIndexerActionHome.create( action, solr( ) ), solr( ) );
        _listActions.add( created );
        return created;
    }

    @AfterEach
    protected void removeActions( )
    {
        SolrIndexerService.removeActions( _listActions, solr( ) );
        // one instance for all the tests of the class
        _listActions.clear( );
        _nCommits = 0;
        _sbLogs = new StringBuilder( );
    }

    /**
     * @return the documents of the actions still in the table
     */
    private List<String> left( )
    {
        return _listActions.stream( ).filter( action -> SolrIndexerActionHome.findByPrimaryKey( action.getIdAction( ), solr( ) ) != null )
                .map( SolrIndexerAction::getIdDocument ).toList( );
    }

    private int countCommits( int nActions, int nCommitSize ) throws Exception
    {
        createActions( nActions );
        _nCommits = 0;
        SolrIndexerService.processByGroup( _listActions, nCommitSize, action -> true, ( ) -> _nCommits++, LOCK_HELD, solr( ), _sbLogs );
        assertTrue( left( ).isEmpty( ) );
        _listActions.clear( );
        return _nCommits;
    }

    @Test
    public void testNumberOfCommits( ) throws Exception
    {
        assertEquals( 0, countCommits( 0, 2 ) );
        assertEquals( 1, countCommits( 1, 2 ) );
        assertEquals( 2, countCommits( 4, 2 ) );
        assertEquals( 3, countCommits( 5, 2 ) );
        assertEquals( 1, countCommits( 5, 100 ) );
        assertEquals( 2, countCommits( 2, 0 ), "wrong size in the properties: one commit for an action" );
    }

    @Test
    public void testActionsStayUntilTheCommit( ) throws Exception
    {
        createActions( 3 );
        SolrIndexerService.processByGroup( _listActions, 3, action -> true, ( ) -> assertEquals( 3, left( ).size( ) ), LOCK_HELD, solr( ), _sbLogs );
        assertTrue( left( ).isEmpty( ) );
    }

    @Test
    public void testFailedCommitLeavesItsGroupAndTheNextOnes( )
    {
        createActions( 5 );
        assertThrows( SolrServerException.class, ( ) -> SolrIndexerService.processByGroup( _listActions, 2, action -> true, ( ) -> {
            if ( ++_nCommits == 2 )
            {
                throw new SolrServerException( "no answer" );
            }
        }, LOCK_HELD, solr( ), _sbLogs ) );
        assertEquals( List.of( "2", "3", "4" ), left( ) );
    }

    @Test
    public void testRefusedDocumentLeavesOnlyItsAction( ) throws Exception
    {
        createActions( 5 );
        SolrIndexerService.processByGroup( _listActions, 3, action -> !"1".equals( action.getIdDocument( ) ), ( ) -> _nCommits++, LOCK_HELD, solr( ), _sbLogs );
        assertEquals( List.of( "1" ), left( ) );
        assertEquals( 2, _nCommits );
    }

    /**
     * Sent alone, the resource would be removed by its deletion at the next run. Both wait, and the next run does them in their order.
     */
    @Test
    public void testSendingWaitsForTheFailedDeletionOfItsResource( ) throws Exception
    {
        createAction( "1", IndexerAction.TASK_DELETE );
        createAction( "2", IndexerAction.TASK_DELETE );
        createAction( "1", IndexerAction.TASK_CREATE );
        createAction( "2", IndexerAction.TASK_CREATE );
        Set<String> setIndex = new HashSet<>( );

        // groups of two: the sending waits also in the next group
        SolrIndexerService.processByGroup( _listActions, 2,
                action -> !( "1".equals( action.getIdDocument( ) ) && action.getIdTask( ) == IndexerAction.TASK_DELETE ) && process( action, setIndex ),
                ( ) -> _nCommits++, LOCK_HELD, solr( ), _sbLogs );

        assertEquals( List.of( "1", "1" ), left( ) );
        assertEquals( Set.of( "2" ), setIndex );
        assertEquals( "Sending of the resource GROUP #1 left for the next indexing: its deletion is not done", _sbLogs.toString( ).trim( ) );

        List<SolrIndexerAction> listNextRun = SolrIndexerActionHome.getList( solr( ) ).stream( ).filter( action -> "GROUP".equals( action.getTypeResource( ) ) )
                .toList( );
        SolrIndexerService.processByGroup( listNextRun, 2, action -> process( action, setIndex ), ( ) -> _nCommits++, LOCK_HELD, solr( ), _sbLogs );
        assertTrue( left( ).isEmpty( ) );
        assertEquals( Set.of( "1", "2" ), setIndex, "the document is there at the end" );
    }

    /**
     * Does an action on an index kept in memory
     */
    private static boolean process( SolrIndexerAction action, Set<String> setIndex )
    {
        if ( action.getIdTask( ) == IndexerAction.TASK_DELETE )
        {
            setIndex.remove( action.getIdDocument( ) );
        }
        else
        {
            setIndex.add( action.getIdDocument( ) );
        }
        return true;
    }

    /**
     * The sending of a resource that no longer exists may always fail: its deletion is done
     */
    @Test
    public void testDeletionDoesNotWaitForAFailedSending( ) throws Exception
    {
        SolrIndexerAction sending = createAction( "1", IndexerAction.TASK_MODIFY );
        SolrIndexerAction deletion = createAction( "1", IndexerAction.TASK_DELETE );
        SolrIndexerService.processByGroup( _listActions, 10, action -> action != sending, ( ) -> _nCommits++, LOCK_HELD, solr( ), _sbLogs );
        assertNotNull( SolrIndexerActionHome.findByPrimaryKey( sending.getIdAction( ), solr( ) ) );
        assertNull( SolrIndexerActionHome.findByPrimaryKey( deletion.getIdAction( ), solr( ) ) );
    }

    /**
     * The run that lost the lock during a commit does not touch the table any more: another run reads it
     */
    @Test
    public void testLostLockLeavesTheGroup( )
    {
        createActions( 3 );
        assertThrows( IllegalStateException.class, ( ) -> SolrIndexerService.processByGroup( _listActions, 3, action -> true, ( ) -> _nCommits++, ( ) -> {
            if ( _nCommits > 0 )
            {
                throw new IllegalStateException( "lock lost" );
            }
        }, solr( ), _sbLogs ) );
        assertEquals( 3, left( ).size( ) );
    }
}
