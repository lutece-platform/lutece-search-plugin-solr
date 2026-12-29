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

import java.util.List;

import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerAction;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerActionHome;
import fr.paris.lutece.plugins.search.solr.service.SolrPlugin;
import fr.paris.lutece.portal.business.indexeraction.IndexerAction;
import fr.paris.lutece.portal.business.page.Page;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.test.LuteceTestCase;

/**
 * The actions on the pages of the site, that no indexer handles: the incremental indexing indexes every page again.
 */
public class SolrPageActionsTest extends LuteceTestCase
{
    private static final String TYPE_WITHOUT_INDEXER = "TYPE_WITHOUT_INDEXER";

    private static final String TYPE = SolrIndexerService.getIndexers( ).stream( ).flatMap( indexer -> indexer.getResourcesName( ).stream( ) )
            .filter( type -> !SolrIndexerService.isProcessedByModule( type ) ).findFirst( ).orElseThrow( );

    private static SolrIndexerAction createAction( String strIdDocument, String strType, Plugin plugin )
    {
        return createAction( strIdDocument, strType, IndexerAction.TASK_MODIFY, plugin );
    }

    private static SolrIndexerAction createAction( String strIdDocument, String strType, int nIdTask, Plugin plugin )
    {
        SolrIndexerAction action = new SolrIndexerAction( );
        action.setIdDocument( strIdDocument );
        action.setIdPortlet( -1 );
        action.setIdTask( nIdTask );
        action.setTypeResource( strType );

        return SolrIndexerActionHome.findByPrimaryKey( SolrIndexerActionHome.create( action, plugin ), plugin );
    }

    /**
     * The actions on the pages leave the table with one line in the journal, the ones of another resource without indexer stay.
     */
    @Test
    public void testPageActionsAreRemovedAndTheOthersKept( )
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        SolrIndexerAction page1 = createAction( "1", Page.RESOURCE_TYPE, plugin );
        SolrIndexerAction page2 = createAction( "2", Page.RESOURCE_TYPE, plugin );
        SolrIndexerAction other = createAction( "3", TYPE_WITHOUT_INDEXER, plugin );
        StringBuilder sbLogs = new StringBuilder( );

        try
        {
            List<SolrIndexerAction> listLeft = SolrIndexerService.removePageActions( List.of( page1, page2, other ), plugin, sbLogs );

            assertEquals( List.of( other ), listLeft );
            assertNull( SolrIndexerActionHome.findByPrimaryKey( page1.getIdAction( ), plugin ) );
            assertNull( SolrIndexerActionHome.findByPrimaryKey( page2.getIdAction( ), plugin ) );
            assertNotNull( SolrIndexerActionHome.findByPrimaryKey( other.getIdAction( ), plugin ) );
            assertTrue( sbLogs.toString( ).startsWith( "2 action(s) on the pages removed" ) );
        }
        finally
        {
            SolrIndexerActionHome.remove( page1.getIdAction( ), plugin );
            SolrIndexerActionHome.remove( page2.getIdAction( ), plugin );
            SolrIndexerActionHome.remove( other.getIdAction( ), plugin );
        }
    }

    /**
     * A full indexing keeps the actions created while it runs.
     */
    @Test
    public void testActionCreatedDuringAFullIndexingStays( )
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        SolrIndexerAction before = createAction( "4", TYPE_WITHOUT_INDEXER, plugin );
        SolrIndexerAction during = createAction( "4", TYPE_WITHOUT_INDEXER, plugin );

        try
        {
            SolrIndexerService.removeActions( List.of( before ), plugin );
            assertNull( SolrIndexerActionHome.findByPrimaryKey( before.getIdAction( ), plugin ) );
            assertNotNull( SolrIndexerActionHome.findByPrimaryKey( during.getIdAction( ), plugin ) );
        }
        finally
        {
            SolrIndexerActionHome.remove( during.getIdAction( ), plugin );
        }
    }

    /**
     * Without action on a page, nothing is written in the journal.
     */
    @Test
    public void testNoLineWithoutPageAction( )
    {
        StringBuilder sbLogs = new StringBuilder( );

        assertTrue( SolrIndexerService.removePageActions( List.of( ), PluginService.getPlugin( SolrPlugin.PLUGIN_NAME ), sbLogs ).isEmpty( ) );
        assertEquals( 0, sbLogs.length( ) );
    }

    /**
     * Of the actions of a resource, the last sending (creation or modification) and the last deletion are left, in their order. Another resource is not a
     * repetition, and the actions without indexer stay.
     */
    @Test
    public void testRepeatedActionsAreDoneOnce( )
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        SolrIndexerAction creation = createAction( "5", TYPE, IndexerAction.TASK_CREATE, plugin );
        SolrIndexerAction otherResource = createAction( "6", TYPE, IndexerAction.TASK_CREATE, plugin );
        SolrIndexerAction change = createAction( "5", TYPE, IndexerAction.TASK_MODIFY, plugin );
        SolrIndexerAction unknown1 = createAction( "5", TYPE_WITHOUT_INDEXER, plugin );
        SolrIndexerAction unknown2 = createAction( "5", TYPE_WITHOUT_INDEXER, plugin );
        SolrIndexerAction deletion = createAction( "5", TYPE, IndexerAction.TASK_DELETE, plugin );
        List<SolrIndexerAction> listActions = List.of( creation, otherResource, change, unknown1, unknown2, deletion );
        StringBuilder sbLogs = new StringBuilder( );

        try
        {
            assertEquals( List.of( otherResource, change, unknown1, unknown2, deletion ),
                    SolrIndexerService.removeRepeatedActions( listActions, plugin, sbLogs ) );
            assertNull( SolrIndexerActionHome.findByPrimaryKey( creation.getIdAction( ), plugin ) );
            assertNotNull( SolrIndexerActionHome.findByPrimaryKey( change.getIdAction( ), plugin ) );
            assertTrue( sbLogs.toString( ).startsWith( "1 repeated action(s) removed" ) );
        }
        finally
        {
            SolrIndexerService.removeActions( listActions, plugin );
        }
    }

    /**
     * The last task asked is the last one done: a resource created, deleted then modified ends indexed, a resource deleted last ends removed.
     */
    @Test
    public void testLastTaskIsTheLastOneDone( )
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        SolrIndexerAction creation = createAction( "7", TYPE, IndexerAction.TASK_CREATE, plugin );
        SolrIndexerAction deletion = createAction( "7", TYPE, IndexerAction.TASK_DELETE, plugin );
        SolrIndexerAction change = createAction( "7", TYPE, IndexerAction.TASK_MODIFY, plugin );
        SolrIndexerAction lastDeletion = createAction( "7", TYPE, IndexerAction.TASK_DELETE, plugin );

        try
        {
            assertEquals( List.of( deletion, change ),
                    SolrIndexerService.removeRepeatedActions( List.of( creation, deletion, change ), plugin, new StringBuilder( ) ) );
            assertEquals( List.of( change, lastDeletion ),
                    SolrIndexerService.removeRepeatedActions( List.of( deletion, change, lastDeletion ), plugin, new StringBuilder( ) ) );
        }
        finally
        {
            SolrIndexerService.removeActions( List.of( creation, deletion, change, lastDeletion ), plugin );
        }
    }
}
