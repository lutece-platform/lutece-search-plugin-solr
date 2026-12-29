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
import java.util.List;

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

    private static Plugin solr( )
    {
        return PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
    }

    private void createActions( int nActions )
    {
        for ( int i = 0; i < nActions; i++ )
        {
            SolrIndexerAction action = new SolrIndexerAction( );
            action.setIdDocument( String.valueOf( i ) );
            action.setIdPortlet( -1 );
            action.setIdTask( IndexerAction.TASK_MODIFY );
            action.setTypeResource( "GROUP" );
            _listActions.add( SolrIndexerActionHome.findByPrimaryKey( SolrIndexerActionHome.create( action, solr( ) ), solr( ) ) );
        }
    }

    @AfterEach
    protected void removeActions( )
    {
        SolrIndexerService.removeActions( _listActions, solr( ) );
        // one instance for all the tests of the class
        _listActions.clear( );
        _nCommits = 0;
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
        SolrIndexerService.processByGroup( _listActions, nCommitSize, action -> true, ( ) -> _nCommits++, LOCK_HELD, solr( ) );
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
        SolrIndexerService.processByGroup( _listActions, 3, action -> true, ( ) -> assertEquals( 3, left( ).size( ) ), LOCK_HELD, solr( ) );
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
        }, LOCK_HELD, solr( ) ) );
        assertEquals( List.of( "2", "3", "4" ), left( ) );
    }

    @Test
    public void testRefusedDocumentLeavesOnlyItsAction( ) throws Exception
    {
        createActions( 5 );
        SolrIndexerService.processByGroup( _listActions, 3, action -> !"1".equals( action.getIdDocument( ) ), ( ) -> _nCommits++, LOCK_HELD, solr( ) );
        assertEquals( List.of( "1" ), left( ) );
        assertEquals( 2, _nCommits );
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
        }, solr( ) ) );
        assertEquals( 3, left( ).size( ) );
    }
}
