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

import org.apache.solr.common.SolrException;
import org.apache.commons.lang3.exception.ExceptionUtils;
import fr.paris.lutece.portal.service.util.RepeatedErrorLog;
import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.function.Predicate;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.util.ClientUtils;
import org.apache.solr.common.SolrInputDocument;

import fr.paris.lutece.plugins.search.solr.business.SolrServerService;
import fr.paris.lutece.plugins.search.solr.business.field.Field;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerAction;
import fr.paris.lutece.plugins.search.solr.business.indexeraction.SolrIndexerActionHome;
import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLock;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingCommand;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingLockService;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingOrigin;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingRun;
import fr.paris.lutece.plugins.search.solr.service.SolrPlugin;
import fr.paris.lutece.plugins.search.solr.util.SolrConstants;
import fr.paris.lutece.portal.business.indexeraction.IndexerAction;
import fr.paris.lutece.portal.business.page.Page;
import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.plugin.PluginService;
import fr.paris.lutece.portal.service.search.IndexationService;
import fr.paris.lutece.portal.service.search.SearchItem;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import fr.paris.lutece.portal.service.util.AppPathService;
import fr.paris.lutece.portal.service.util.AppPropertiesService;
import jakarta.enterprise.inject.spi.CDI;

/**
 *
 * SolrIndexerService
 *
 */
public final class SolrIndexerService
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final RepeatedErrorLog OUTAGES = new RepeatedErrorLog( LOGGER );
    private static final String OUTAGE = "indexing";
    private static final List<SolrIndexer> INDEXERS = initIndexersList( );
    private static final String PARAM_TYPE_PAGE = "PAGE";
    /** The run of this instance holding the indexing lock, null outside of a run */
    private static volatile SolrIndexingRun _currentRun;
    private static final String PROPERTY_SITE = "lutece.name";
    private static final String PROPERTY_PROD_URL = "lutece.prod.url";
    private static final String PROPERTY_BASE_URL = "lutece.base.url";
    private static final String LOG_ERROR = " - ERROR : ";
    private static final String LOG_END_OF_LINE = "\r\n";
    private static final String PROPERTY_COMMIT_SIZE = "solr.indexer.commit.size";
    private static final int DEFAULT_COMMIT_SIZE = 10000;

    /**
     * Empty private constructor
     */
    private SolrIndexerService( )
    {
    }

    /**
     * Returns the Solr client, resolving it lazily on first use so that no connection or credential lookup happens at class-load time.
     *
     * @return the Solr client
     */
    private static SolrClient getSolrServer( )
    {
        return SolrServerService.getInstance( ).getSolrServer( );
    }

    /**
     * Returns the indexers List
     * 
     * @return the indexers List
     */
    public static List<SolrIndexer> getIndexers( )
    {
        return new ArrayList<>( INDEXERS );
    }

    /**
     * Index one document without committing
     * 
     * @param solrItem
     *            The item
     * @param sbLogs
     *            StringBuilder to write to
     * @throws IOException
     *             i/o exception
     */
    private static void writeNoCommit( SolrItem solrItem, StringBuilder sbLogs ) throws IOException
    {
        try
        {
            add( solrItem, sbLogs );
        }
        catch( Exception e )
        {
            sbLogs.append( "\r\nDocument : " ).append( solrItem.getUid( ) );
            printIndexMessage( e, sbLogs, "document " + solrItem.getUid( ) );
        }
    }

    /**
     * Sends a document to Solr, without commit
     *
     * @param solrItem
     *            the document
     * @param sbLogs
     *            the journal of the indexing
     * @throws SolrServerException
     *             if Solr does not answer
     * @throws IOException
     *             if Solr does not answer
     */
    private static void add( SolrItem solrItem, StringBuilder sbLogs ) throws SolrServerException, IOException
    {
        sbLogs.append( "Indexing " );
        sbLogs.append( solrItem.getType( ) );
        sbLogs.append( " #" );
        sbLogs.append( solrItem.getUid( ) );
        sbLogs.append( " - " );
        sbLogs.append( solrItem.getTitle( ) );
        SolrInputDocument solrInputDocument = solrItem2SolrInputDocument( solrItem );
        getSolrServer( ).add( solrInputDocument );
        sbLogs.append( "\r\n" );
    }

    /**
     * Index one document, called by plugin indexers
     * 
     * @param solrItem
     *            The item
     * @throws IOException
     *             i/o exception
     */
    public static void write( SolrItem solrItem ) throws IOException
    {
        write( solrItem, currentJournal( ) );
    }

    /**
     * Index one document, called by external code
     * 
     * @param solrItem
     *            The item
     * @param sbLogs
     *            StringBuilder to write to
     * @throws IOException
     *             i/o exception
     */
    public static void write( SolrItem solrItem, StringBuilder sbLogs ) throws IOException
    {
        try
        {
            writeNoCommit( solrItem, sbLogs );
            commit( );
            heartbeat( );
        }
        catch( Exception e )
        {
            printIndexMessage( e, sbLogs );
        }
    }

    /**
     * Index a collection of documents, called by plugin indexers
     * 
     * @param solrItems
     *            The item
     * @throws IOException
     *             i/o exception
     */
    public static void write( Collection<SolrItem> solrItems ) throws IOException
    {
        write( solrItems, currentJournal( ) );
    }

    /**
     * Index a collection of documents, called by external code
     * 
     * @param solrItems
     *            The item
     * @param sbLogs
     *            StringBuilder to write to
     * @throws IOException
     *             i/o exception
     */
    public static void write( Collection<SolrItem> solrItems, StringBuilder sbLogs ) throws IOException
    {
        try
        {
            int commitSize = Integer.parseInt( AppPropertiesService.getProperty( PROPERTY_COMMIT_SIZE ) );
            int count = 0;
            provideExternalFields( solrItems );
            
            for ( SolrItem solrItem : solrItems )
            {
                count++;
                writeNoCommit( solrItem, sbLogs );
                if ( count % commitSize == 0 )
                {
                    commit( );
                    heartbeat( );
                }
            }
            commit( );
            heartbeat( );
        }
        catch( Exception e )
        {
            printIndexMessage( e, sbLogs );
        }
    }

    /**
     * Index a collection of documents, for a caller that has to know whether it succeeded : contrary to {@link #write(Collection, StringBuilder)}, the error
     * is thrown and is not written in the log. A document refused by Solr does not prevent the next ones from being indexed, the first refusal is thrown at
     * the end.
     *
     * @param solrItems
     *            The items
     * @param sbLogs
     *            StringBuilder to write to
     * @throws SolrServerException
     *             if Solr does not answer
     * @throws IOException
     *             if Solr does not answer
     */
    public static void writeOrFail( Collection<SolrItem> solrItems, StringBuilder sbLogs ) throws SolrServerException, IOException
    {
        int nCommitSize = Integer.parseInt( AppPropertiesService.getProperty( PROPERTY_COMMIT_SIZE ) );
        int nCount = 0;
        RuntimeException refusal = null;
        provideExternalFields( solrItems );

        for ( SolrItem solrItem : solrItems )
        {
            nCount++;
            try
            {
                add( solrItem, sbLogs );
            }
            catch( RuntimeException e )
            {
                sbLogs.append( LOG_ERROR ).append( e.getMessage( ) ).append( LOG_END_OF_LINE );
                refusal = refusal == null ? e : refusal;
            }
            if ( nCount % nCommitSize == 0 )
            {
                commit( );
                heartbeat( );
            }
        }
        commit( );
        heartbeat( );

        if ( refusal != null )
        {
            throw refusal;
        }
    }

    /**
     * Process the indexing, when no other indexing runs on any instance of the site. Called by other plugins: the
     * indexing daemon and the manual indexing take the lock themselves ({@link #startRun(SolrIndexingOrigin, SolrIndexingCommand)}).
     *
     * @param bCreate
     *            tell if it's total indexing or total (total = true)
     * @return the result log of the indexing, or the reason why it did not start
     */
    public static String processIndexing( boolean bCreate )
    {
        return processWithLock( bCreate ? SolrIndexingCommand.TOTAL : SolrIndexingCommand.INCREMENTAL );
    }

    /**
     * Runs a command for another plugin, when the indexing lock is free.
     *
     * @param command
     *            the command
     * @return the logs of the run, or the reason why it did not start
     */
    private static String processWithLock( SolrIndexingCommand command )
    {
        SolrIndexingRun run = startRun( SolrIndexingOrigin.API, command );
        if ( run == null )
        {
            String strRefusal = "Solr indexing not started: " + SolrIndexingLockService.describe( getLockService( ).getLock( ) ) + LOG_END_OF_LINE;
            LOGGER.info( strRefusal.trim( ) );

            return strRefusal;
        }

        return processRun( run );
    }

    /**
     * @return the indexing lock service
     */
    private static SolrIndexingLockService getLockService( )
    {
        return CDI.current( ).select( SolrIndexingLockService.class ).get( );
    }

    /**
     * Takes the indexing lock shared by the instances of the site, without waiting.
     *
     * @param origin
     *            the origin of the run
     * @param command
     *            the command
     * @return the run holding the lock, to give to {@link #processRun(SolrIndexingRun)}, or null if another run holds
     *         the lock
     */
    public static SolrIndexingRun startRun( SolrIndexingOrigin origin, SolrIndexingCommand command )
    {
        return getLockService( ).tryAcquire( origin, command );
    }

    /**
     * Describes the run holding the indexing lock.
     *
     * @return the lock row, or null when no run ever took it
     */
    public static SolrIndexingLock getIndexingLock( )
    {
        return getLockService( ).getLock( );
    }

    /**
     * Runs the command of a run holding the indexing lock, then releases the lock, whatever happens. The run is the
     * current run of the instance meanwhile: its journal receives the logs of the indexers.
     *
     * @param run
     *            the run returned by {@link #startRun(SolrIndexingOrigin, SolrIndexingCommand)}
     * @return the journal of the run
     */
    public static synchronized String processRun( SolrIndexingRun run )
    {
        _currentRun = run;
        try
        {
            switch( run.getCommand( ) )
            {
                case TOTAL:
                    runIndexing( run, true );
                    break;
                case INCREMENTAL:
                    runIndexing( run, false );
                    break;
                case DELETE:
                    runDel( run );
                    break;
                default:
                    throw new IllegalArgumentException( "Unknown solr indexing command " + run.getCommand( ) );
            }
        }
        catch( RuntimeException e )
        {
            run.markFailed( );
            run.getJournal( ).append( " caught a " ).append( e.getClass( ) ).append( LOG_END_OF_LINE );
            logIndexingError( e, null );
        }
        finally
        {
            _currentRun = null;
            getLockService( ).release( run );
        }

        return run.getJournal( ).toString( );
    }

    /**
     * Renews the lease of the current run, when the heartbeat interval has elapsed. Called after each commit.
     */
    private static void heartbeat( )
    {
        SolrIndexingRun run = _currentRun;
        if ( run != null )
        {
            getLockService( ).heartbeat( run );
        }
    }

    /**
     * Renews the lease of the current run, then stops it if it lost the lock. Called between two indexers or two
     * actions.
     *
     * @param run
     *            the run
     */
    private static void checkpoint( SolrIndexingRun run )
    {
        getLockService( ).heartbeat( run );
        run.checkNotLost( );
    }

    /**
     * @return the journal of the current run, or a buffer that nobody reads outside of a run
     */
    private static StringBuilder currentJournal( )
    {
        SolrIndexingRun run = _currentRun;

        return ( run != null ) ? run.getJournal( ) : new StringBuilder( );
    }

    private static void runIndexing( SolrIndexingRun run, boolean bCreateIndex )
    {
        StringBuilder sbLogs = run.getJournal( );
        String strWebappNameEscaped = ClientUtils.escapeQueryChars( getWebAppName( ) );

        try
        {
            Date start = new Date( );

            if ( bCreateIndex )
            {
                processFullIndexing( run, strWebappNameEscaped );
            }
            else
            {
                processIncrementalIndexing( run, strWebappNameEscaped );
            }

            commit( );
            getSolrServer( ).optimize( );

            Date end = new Date( );
            sbLogs.append( "Duration of the treatment : " );
            sbLogs.append( end.getTime( ) - start.getTime( ) );
            sbLogs.append( " milliseconds\r\n" );
        }
        catch( Exception e )
        {
            run.markFailed( );
            sbLogs.append( " caught a " );
            sbLogs.append( e.getClass( ) );
            sbLogs.append( "\r\n with message: " );
            sbLogs.append( e.getMessage( ) );
            sbLogs.append( "\r\n See error logs for the stacktrace.\r\n" );
            logIndexingError( e, null );
        }
    }

    private static void processFullIndexing( SolrIndexingRun run, String strWebappNameEscaped ) throws SolrServerException, IOException
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        StringBuilder sbLogs = run.getJournal( );

        sbLogs.append( "\r\nIndexing all contents ...\r\n" );

        // the actions of the changes made before the indexing : it does them all
        Collection<SolrIndexerAction> listDone = SolrIndexerActionHome.getList( plugin );

        // Remove all indexed values of this site
        getSolrServer( ).deleteByQuery( SearchItem.FIELD_UID + ":" + strWebappNameEscaped + SolrConstants.CONSTANT_UNDERSCORE + SolrConstants.CONSTANT_WILDCARD );

        for ( SolrIndexer solrIndexer : INDEXERS )
        {
            checkpoint( run );
            if ( solrIndexer.isEnable( ) )
            {
                sbLogs.append( "\r\nIndexer : " );
                sbLogs.append( solrIndexer.getName( ) );
                sbLogs.append( " - " );
                sbLogs.append( solrIndexer.getDescription( ) );
                sbLogs.append( LOG_END_OF_LINE );

                // the indexer will call write(doc)
                List<String> lstErrors = solrIndexer.indexDocuments( );

                if ( lstErrors != null )
                {
                    for ( String strError : lstErrors )
                    {
                        sbLogs.append( "ERROR : " );
                        sbLogs.append( strError );
                        sbLogs.append( LOG_END_OF_LINE );
                    }
                }
            }
        }

        // Remove these actions, unless another run took the lock meanwhile
        checkpoint( run );
        removeActions( listDone, plugin );
    }

    /**
     * Removes the actions that an indexing has done. The ones created while it ran stay : their resource may have been read before the change.
     *
     * @param actions
     *            the actions read before the indexing
     * @param plugin
     *            the plugin
     */
    static void removeActions( Collection<SolrIndexerAction> actions, Plugin plugin )
    {
        for ( SolrIndexerAction action : actions )
        {
            SolrIndexerActionHome.remove( action.getIdAction( ), plugin );
        }
    }

    private static void processIncrementalIndexing( SolrIndexingRun run, String strWebappNameEscaped ) throws SolrServerException, IOException
    {
        Plugin plugin = PluginService.getPlugin( SolrPlugin.PLUGIN_NAME );
        StringBuilder sbLogs = run.getJournal( );

        sbLogs.append( "\r\nIncremental Indexing ...\r\n" );

        // incremental indexing
        List<SolrIndexerAction> actions = removeRepeatedActions(
                removePageActions( SolrIndexerActionHome.getList( plugin ), plugin, sbLogs ), plugin, sbLogs );

        processByGroup( actions, AppPropertiesService.getPropertyInt( PROPERTY_COMMIT_SIZE, DEFAULT_COMMIT_SIZE ),
                action -> processIndexingAction( action, strWebappNameEscaped, sbLogs ), SolrIndexerService::commit, ( ) -> checkpoint( run ), plugin, sbLogs );

        // reindexing all pages.
        getSolrServer( ).deleteByQuery( SearchItem.FIELD_TYPE + ":" + PARAM_TYPE_PAGE + " AND " + SearchItem.FIELD_UID + ":" + strWebappNameEscaped
                + SolrConstants.CONSTANT_UNDERSCORE + SolrConstants.CONSTANT_WILDCARD );

        for ( SolrIndexer indexer : INDEXERS )
        {
            if ( indexer.isEnable( ) && SolrPageIndexer.NAME.equals( indexer.getName( ) ) )
            {
                indexer.indexDocuments( );

                break;
            }
        }
    }

    /**
     * The commit of a group of actions
     */
    @FunctionalInterface
    interface GroupCommit
    {
        /**
         * Commits what was sent to Solr
         *
         * @throws SolrServerException
         *             if Solr does not answer
         * @throws IOException
         *             if Solr does not answer
         */
        void commit( ) throws SolrServerException, IOException;
    }

    /**
     * Processes the actions of the incremental indexing, with one commit for a group of actions. The actions of a group leave the table after the commit
     * that covers them, if the run still holds the lock: when the commit fails or the lock is lost, the run stops and they stay, to be done again by the
     * next one. An action that is not done stays too, without preventing the others of its group from leaving.
     * <p>
     * When a deletion is not done, the next sendings of the same resource wait with it: done alone, they would be undone by the deletion at the next run. The
     * contrary is not needed: a sending writes the resource as it is when it is done, so a deletion does not wait for a sending that failed, which may never
     * succeed when the resource no longer exists.
     * </p>
     *
     * @param actions
     *            the actions
     * @param nCommitSize
     *            the number of actions of a group
     * @param processing
     *            sends the document or the removal of an action, without commit, and tells whether it is done
     * @param commit
     *            the commit
     * @param checkpoint
     *            renews the lock, and throws an exception when it is lost
     * @param plugin
     *            the plugin
     * @param sbLogs
     *            the journal of the indexing, names the resources whose sending waits
     * @throws SolrServerException
     *             if Solr does not answer to a commit
     * @throws IOException
     *             if Solr does not answer to a commit
     */
    static void processByGroup( List<SolrIndexerAction> actions, int nCommitSize, Predicate<SolrIndexerAction> processing, GroupCommit commit,
            Runnable checkpoint, Plugin plugin, StringBuilder sbLogs ) throws SolrServerException, IOException
    {
        List<SolrIndexerAction> listDone = new ArrayList<>( );
        Set<List<Object>> setDeletionsNotDone = new HashSet<>( );
        int nCount = 0;

        for ( SolrIndexerAction action : actions )
        {
            checkpoint.run( );
            List<Object> resource = Arrays.asList( action.getTypeResource( ), action.getIdDocument( ) );
            boolean bDeletion = action.getIdTask( ) == IndexerAction.TASK_DELETE;
            if ( !bDeletion && setDeletionsNotDone.contains( resource ) )
            {
                sbLogs.append( "Sending of the resource " ).append( action.getTypeResource( ) ).append( " #" ).append( action.getIdDocument( ) )
                        .append( " left for the next indexing: its deletion is not done" ).append( LOG_END_OF_LINE );
            }
            else
                if ( processing.test( action ) )
                {
                    listDone.add( action );
                }
                else
                    if ( bDeletion && !isProcessedByModule( action.getTypeResource( ) ) )
                    {
                        setDeletionsNotDone.add( resource );
                    }
            nCount++;

            if ( nCount % Math.max( nCommitSize, 1 ) == 0 || nCount == actions.size( ) )
            {
                if ( !listDone.isEmpty( ) )
                {
                    commit.commit( );
                }
                checkpoint.run( );
                removeActions( listDone, plugin );
                listDone.clear( );
            }
        }
        checkpoint.run( );
    }

    /**
     * Removes the actions on the pages of the site that no indexer handles: every page is indexed again at each incremental indexing, these actions have
     * nothing more to do and would stay in the table forever. The actions of the other resources without indexer are kept, their plugin may be disabled for
     * a while.
     *
     * @param actions
     *            the actions of the incremental indexing
     * @param plugin
     *            the plugin
     * @param sbLogs
     *            the journal of the indexing
     * @return the actions left to process
     */
    static List<SolrIndexerAction> removePageActions( Collection<SolrIndexerAction> actions, Plugin plugin, StringBuilder sbLogs )
    {
        List<SolrIndexerAction> listActions = new ArrayList<>( );
        int nPageActions = 0;

        for ( SolrIndexerAction action : actions )
        {
            if ( Page.RESOURCE_TYPE.equals( action.getTypeResource( ) ) && findSolrIndexer( Page.RESOURCE_TYPE ) == null )
            {
                SolrIndexerActionHome.remove( action.getIdAction( ), plugin );
                nPageActions++;
            }
            else
            {
                listActions.add( action );
            }
        }

        if ( nPageActions > 0 )
        {
            sbLogs.append( nPageActions ).append( " action(s) on the pages removed: all the pages are indexed again" ).append( LOG_END_OF_LINE );
        }

        return listActions;
    }

    /**
     * Keeps the last action of each group of identical ones (same resource, same task), and removes the others: a resource changed several times since the
     * last indexing is read and sent once. A creation and a modification are the same task: both send the resource as it is now. A deletion is another one:
     * the last deletion and the last sending of a resource are kept in their order, so the last task asked is the last one done. The action kept leaves the
     * table when it is done, and an action created meanwhile is not in the list: no change is lost. The actions without indexer and the ones that a module
     * processes itself are not touched.
     *
     * @param actions
     *            the actions of the incremental indexing
     * @param plugin
     *            the plugin
     * @param sbLogs
     *            the journal of the indexing
     * @return the actions left to process, in the same order
     */
    static List<SolrIndexerAction> removeRepeatedActions( Collection<SolrIndexerAction> actions, Plugin plugin, StringBuilder sbLogs )
    {
        Map<List<Object>, Integer> mapLastActions = new HashMap<>( );
        for ( SolrIndexerAction action : actions )
        {
            mapLastActions.merge( actionKey( action ), action.getIdAction( ), Math::max );
        }

        List<SolrIndexerAction> listActions = new ArrayList<>( );
        int nRepeated = 0;
        for ( SolrIndexerAction action : actions )
        {
            if ( mapLastActions.get( actionKey( action ) ) == action.getIdAction( ) || findSolrIndexer( action.getTypeResource( ) ) == null
                    || isProcessedByModule( action.getTypeResource( ) ) )
            {
                listActions.add( action );
            }
            else
            {
                SolrIndexerActionHome.remove( action.getIdAction( ), plugin );
                nRepeated++;
            }
        }

        if ( nRepeated > 0 )
        {
            sbLogs.append( nRepeated ).append( " repeated action(s) removed: each resource is indexed once" ).append( LOG_END_OF_LINE );
        }

        return listActions;
    }

    private static List<Object> actionKey( SolrIndexerAction action )
    {
        return Arrays.asList( action.getTypeResource( ), action.getIdDocument( ), action.getIdPortlet( ), action.getIdTask( ) == IndexerAction.TASK_DELETE );
    }

    /**
     * Sends the document or the removal of an action to Solr, without commit
     *
     * @param action
     *            the action
     * @param strWebappNameEscaped
     *            the name of the site, prefix of the documents
     * @param sbLogs
     *            the journal of the indexing
     * @return true if the action is done and leaves the table after the commit, false if it stays: error, no indexer or processed by a module
     */
    private static boolean processIndexingAction( SolrIndexerAction action, String strWebappNameEscaped, StringBuilder sbLogs )
    {
        // catch any exception coming from an indexer to prevent global indexation to fail
        try
        {
            SolrIndexer indexer = findSolrIndexer( action.getTypeResource( ) );

            if ( indexer == null && isProcessedByModule( action.getTypeResource( ) ) )
            {
                return false;
            }

            if ( indexer == null )
            {
                sbLogs.append( LOG_ERROR );
                sbLogs.append( " No indexer found for the resource name : " ).append( action.getTypeResource( ) );
                sbLogs.append( LOG_END_OF_LINE );
                OUTAGES.warnWithoutException( "solr.noIndexer." + action.getTypeResource( ),
                        "No Solr indexer for the resources of type " + action.getTypeResource( ) + ", their actions stay in the queue",
                        new NoSuchElementException( action.getTypeResource( ) ) );

                return false;
            }

            if ( action.getIdTask( ) == IndexerAction.TASK_DELETE )
            {
                if ( action.getIdPortlet( ) != IndexationService.ALL_DOCUMENT )
                {
                    // delete only the index linked to this portlet
                    getSolrServer( ).deleteByQuery(
                            SearchItem.FIELD_DOCUMENT_PORTLET_ID + ":" + action.getIdDocument( ) + "&" + Integer.toString( action.getIdPortlet( ) ) + " AND "
                                    + SearchItem.FIELD_UID + ":" + strWebappNameEscaped + SolrConstants.CONSTANT_UNDERSCORE + SolrConstants.CONSTANT_WILDCARD );
                }
                else
                {
                    // delete all index linked to uid. We get the uid of the resource to prefix it like we do during the indexation
                    getSolrServer( ).deleteByQuery( SearchItem.FIELD_UID + ":" + strWebappNameEscaped + SolrConstants.CONSTANT_UNDERSCORE
                            + indexer.getResourceUid( action.getIdDocument( ), action.getTypeResource( ) ) );
                }

                sbLogs.append( "Deleting " );
                sbLogs.append( " #" );
                sbLogs.append( action.getIdDocument( ) );
                sbLogs.append( "\r\n" );
            }
            else
            {
                List<SolrItem> lstItems = indexer.getDocuments( action.getIdDocument( ) );

                if ( CollectionUtils.isNotEmpty( lstItems ) )
                {
                	provideExternalFields( lstItems );
                    for ( SolrItem item : lstItems )
                    {
                        indexSolrItem( action, item, sbLogs );
                    }
                }
            }

            return true;
        }
        catch( Exception e )
        {
            sbLogs.append( "\r\nAction from indexer : " );
            sbLogs.append( action.getIndexerName( ) );
            sbLogs.append( " Action ID : " ).append( action.getIdAction( ) ).append( " - Document ID : " ).append( action.getIdDocument( ) );
            sbLogs.append( LOG_ERROR );
            sbLogs.append( e.getMessage( ) )
                    .append( ( e.getCause( ) != null ) ? ( " : " + e.getCause( ).getMessage( ) ) : SolrConstants.CONSTANT_EMPTY_STRING );
            sbLogs.append( LOG_END_OF_LINE );
            logIndexingError( e, "indexer " + action.getIndexerName( ) + ", document " + action.getIdDocument( ) );

            return false;
        }
    }

    private static void indexSolrItem( SolrIndexerAction action, SolrItem item, StringBuilder sbLogs ) throws SolrServerException, IOException
    {
        if ( ( action.getIdPortlet( ) == IndexationService.ALL_DOCUMENT )
                || ( ( item.getDocPortletId( ) != null ) && item.getDocPortletId( ).equals( item.getUid( ) + "&" + action.getIdPortlet( ) ) ) )
        {
            if ( action.getIdTask( ) == IndexerAction.TASK_CREATE )
            {
                sbLogs.append( "Adding " );
            }
            else
                if ( action.getIdTask( ) == IndexerAction.TASK_MODIFY )
                {
                    sbLogs.append( "Updating " );
                }

            getSolrServer( ).add( solrItem2SolrInputDocument( item ) );

            sbLogs.append( item.getType( ) );
            sbLogs.append( " #" );
            sbLogs.append( item.getUid( ) );
            sbLogs.append( " - " );
            sbLogs.append( item.getTitle( ) );
            sbLogs.append( "\r\n" );
        }
    }

    /**
     * Build the message error of an exception
     * 
     * @param exception
     *            The exception
     * @return the message error of the exception
     */
    public static String buildErrorMessage( Exception exception )
    {
        StringBuilder sb = new StringBuilder( );
        sb.append( exception.getMessage( ) );

        if ( exception.getCause( ) != null )
        {
            sb.append( SolrConstants.CONSTANT_SPACE ).append( SolrConstants.CONSTANT_COLON ).append( SolrConstants.CONSTANT_SPACE );
            sb.append( exception.getCause( ).getMessage( ) );
        }

        return sb.toString( );
    }

    /**
     * Returns the list of all dynamic fields.
     * 
     * @return the list of all additional fields
     */
    public static List<Field> getAdditionalFields( )
    {
        List<Field> lstFields = new ArrayList<>( );
        for ( SolrIndexer solrIndexer : INDEXERS )
        {
            List<Field> lstAdditionalFields = solrIndexer.getAdditionalFields( );

            if ( lstAdditionalFields != null )
            {
                lstFields.addAll( lstAdditionalFields );
            }
        }

        return lstFields;
    }

    /**
     * Adds the exception into the buffer and the StringBuffer
     * 
     * @param exception
     *            Exception to report
     * @param sbLogs
     *            StringBuilder to write to
     */
    private static void printIndexMessage( Exception exception, StringBuilder sbLogs )
    {
        printIndexMessage( exception, sbLogs, null );
    }

    /**
     * Adds the exception into the buffer and the StringBuffer
     * 
     * @param exception
     *            Exception to report
     * @param sbLogs
     *            StringBuilder to write to
     * @param strWhat
     *            what is not indexed, null when it is not known
     */
    private static void printIndexMessage( Exception exception, StringBuilder sbLogs, String strWhat )
    {
        sbLogs.append( LOG_ERROR );
        sbLogs.append( exception.getMessage( ) );

        if ( exception.getCause( ) != null )
        {
            sbLogs.append( " : " );
            sbLogs.append( exception.getCause( ).getMessage( ) );
        }

        sbLogs.append( LOG_END_OF_LINE );
        logIndexingError( exception, strWhat );
    }

    /**
     * Writes an indexing error. A refusal of Solr is written without its message, that quotes the value of the field: it is in the journal of the indexing
     *
     * The same error for several documents is counted: the journal of the indexing has the line of each document
     *
     * @param exception
     *            the exception
     * @param strWhat
     *            what is not indexed, null when it is not known
     */
    private static void logIndexingError( Exception exception, String strWhat )
    {
        String strSubject = strWhat == null ? "" : " (" + strWhat + ")";
        SolrException solrException = ExceptionUtils.throwableOfType( exception, SolrException.class );
        if ( solrException != null )
        {
            OUTAGES.errorWithoutException( "solr.refused." + solrException.code( ), "Solr refuses a document" + strSubject + ": code " + solrException.code( ) + ", "
                    + RepeatedErrorLog.describe( exception ) + " (message in the journal of the indexing)" );
        }
        else
            if ( isOutage( exception ) )
            {
                // the same error for each document, as long as Solr does not answer
                OUTAGES.error( OUTAGE, "Solr does not answer, the documents are not indexed", exception );
            }
            else
            {
                OUTAGES.error( "solr.error." + exception.getClass( ).getName( ), "Solr indexing error" + strSubject, exception );
            }
    }

    /**
     * Tells if Solr could not be reached
     *
     * @param exception
     *            the exception
     * @return true if the connection failed
     */
    static boolean isOutage( Exception exception )
    {
        return ExceptionUtils.indexOfType( exception, SocketException.class ) >= 0 || ExceptionUtils.indexOfType( exception, UnknownHostException.class ) >= 0
                || ExceptionUtils.indexOfType( exception, SocketTimeoutException.class ) >= 0;
    }

    /**
     * Commits the index, and tells once that Solr answers again
     *
     * @throws SolrServerException
     *             if Solr does not answer
     * @throws IOException
     *             if Solr does not answer
     */
    private static void commit( ) throws SolrServerException, IOException
    {
        getSolrServer( ).commit( );
        long lFailures = OUTAGES.end( OUTAGE );

        if ( lFailures > 0 )
        {
            LOGGER.info( "Solr answers again (indexing) after {} error(s) on this instance", lFailures );
        }
    }

    /**
     * Tells whether the actions of a type are processed by the module that creates them
     *
     * @param strType
     *            the type of the resource of an action
     * @return true if the incremental indexing must leave them in the queue
     * @see SolrIndexer#getTypesProcessedByModule()
     */
    static boolean isProcessedByModule( String strType )
    {
        return INDEXERS.stream( ).anyMatch( indexer -> indexer.getTypesProcessedByModule( ).contains( strType ) );
    }

    /**
     * Find the indexer of the resource parameter
     * 
     * @param strResourceName
     *            the name of the resource to index
     * @return the indexer of the resource
     */
    private static SolrIndexer findSolrIndexer( String strResourceName )
    {
        for ( SolrIndexer indexer : INDEXERS )
        {
            List<String> lstResources = indexer.getResourcesName( );

            if ( ( lstResources != null ) && lstResources.contains( strResourceName ) )
            {
                return indexer;
            }
        }

        return null;
    }

    /**
     * Convert a {@link SolrItem} object into a {@link SolrInputDocument} object
     * 
     * @param solrItem
     *            the item to convert
     * @return A {@link SolrInputDocument} object corresponding to the item parameter
     */
    public static SolrInputDocument solrItem2SolrInputDocument( SolrItem solrItem )
    {
        final SolrInputDocument solrInputDocument = new SolrInputDocument( );
        String strWebappName = getWebAppName( );

        if( solrItem.getUid( ) != null ) {
        	// Prefix the uid by the name of the site. Without that, it is necessary imposible to index two resources of two different sites with the same
             // identifier           
        	solrInputDocument.addField( SearchItem.FIELD_UID, strWebappName + SolrConstants.CONSTANT_UNDERSCORE + solrItem.getUid( ) );
        }
        solrInputDocument.addField( SearchItem.FIELD_DATE, solrItem.getDate( ) );
        solrInputDocument.addField( SearchItem.FIELD_TYPE, solrItem.getType( ) );
        solrInputDocument.addField( SearchItem.FIELD_SUMMARY, solrItem.getSummary( ) );
        solrInputDocument.addField( SearchItem.FIELD_TITLE, solrItem.getTitle( ) );
        solrInputDocument.addField( SolrItem.FIELD_SITE, solrItem.getSite( ) );
        solrInputDocument.addField( SearchItem.FIELD_ROLE, solrItem.getRole( ) );
        solrInputDocument.addField( SolrItem.FIELD_XML_CONTENT, solrItem.getXmlContent( ) );
        solrInputDocument.addField( SearchItem.FIELD_URL, solrItem.getUrl( ) );
        solrInputDocument.addField( SolrItem.FIELD_HIERATCHY_DATE, solrItem.getHieDate( ) );
        solrInputDocument.addField( SolrItem.FIELD_CATEGORIE, solrItem.getCategorie( ) );
        solrInputDocument.addField( SolrItem.FIELD_CONTENT, solrItem.getContent( ) );
        solrInputDocument.addField( SolrItem.FIELD_FILE_CONTENT, solrItem.getFileContent( ) );
        solrInputDocument.addField( SolrItem.FIELD_ID_RESOURCE, solrItem.getIdResource( ) );
        solrInputDocument.addField( SearchItem.FIELD_DOCUMENT_PORTLET_ID, solrItem.getDocPortletId( ) );
        // Add the dynamic fields
        // They must be declared into the schema.xml of the solr server
        Map<String, Object> mapDynamicFields = solrItem.getDynamicFields( );

        for ( Entry<String, Object> dynamicField : mapDynamicFields.entrySet( ) )
        {
            solrInputDocument.addField( dynamicField.getKey( ), dynamicField.getValue( ) );
        }
        //Add the child documents
        if ( solrItem.hasChildDocuments())
        {
        	solrItem.getChilSolrInputDocument().forEach((key, child) -> 
        	solrInputDocument.setField( key , child));
        }
      

        return solrInputDocument;
    }

    /**
     * Initialize the indexers List.
     * 
     * @return the indexers List
     */
    private static List<SolrIndexer> initIndexersList( )
    {
        return CDI.current( ).select( SolrIndexer.class ).stream( ).toList( );
    }

    /**
     * Return the url of the Root of the webapp
     * 
     * @return strBase the webapp url
     */
    public static String getRootUrl( )
    {
        return AppPathService.getProdUrl( "" );
    }

    /**
     * Return the url of the Portal of the webapp (eg http://host/WEBAPP/jsp/site/Portal.jsp)
     * 
     * @return strBase the webapp url
     */
    public static String getBaseUrl( )
    {
        String strBaseUrl = getRootUrl( );

        return strBaseUrl + AppPathService.getPortalUrl( );
    }

    /**
     * Return the name of the webapp
     * 
     * @return the name of the webapp
     */
    public static String getWebAppName( )
    {
        return AppPropertiesService.getProperty( PROPERTY_SITE );
    }

    /**
     * Del sorl index related to this site, when no other indexing runs on any instance of the site.
     *
     * @return log of what appended, or the reason why it did not start
     */
    public static String processDel( )
    {
        return processWithLock( SolrIndexingCommand.DELETE );
    }

    private static void runDel( SolrIndexingRun run )
    {
        StringBuilder sbLogs = run.getJournal( );
        String strSite = AppPropertiesService.getProperty( PROPERTY_SITE );

        sbLogs.append( "Delete site : " + strSite + "\r\n" );

        try
        {
            getSolrServer( ).deleteByQuery( SolrItem.FIELD_SITE + ":\"" + strSite + "\"" );
            commit( );
            getSolrServer( ).optimize( );
            LOGGER.info( "Solr index of the site {} deleted", strSite );
        }
        catch( Exception e )
        {
            run.markFailed( );
            LOGGER.error( "The Solr index of the site could not be deleted", e );
            sbLogs.append( ( e.getCause( ) != null ? e.getCause( ).toString( ) : e.toString( ) ) + "\r\n" );
        }
    }

    /**
     * Returns the journal of the run in progress on this instance.
     *
     * @return the journal of the current run, null outside of a run
     * @deprecated each run has its own journal: append to the buffer given to the indexer, or call
     *             {@link #write(SolrItem)} which writes in the journal of the current run
     */
    @Deprecated
    public static StringBuilder getSbLogs( )
    {
        SolrIndexingRun run = _currentRun;

        return ( run != null ) ? run.getJournal( ) : null;
    }

    /**
     * Provide external fields for the solrItem
     * 
     * @param listSolrItem
     *            list of solrItem objects
     */
    private static void provideExternalFields( Collection<SolrItem> listSolrItem  )
    {
        for ( ISolrItemExternalFieldProvider provider : CDI.current( ).select( ISolrItemExternalFieldProvider.class ).stream( ).toList( ) )
        {
            provider.provideFields( listSolrItem );
        }
    }

}
