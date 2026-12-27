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
package fr.paris.lutece.plugins.search.solr.web;

import fr.paris.lutece.portal.service.security.AccessLoggerConstants;
import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLock;
import fr.paris.lutece.plugins.search.solr.indexer.SolrIndexerService;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingCommand;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingLockService;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingOrigin;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingTask;
import fr.paris.lutece.portal.service.admin.AccessDeniedException;
import fr.paris.lutece.portal.service.i18n.I18nService;
import fr.paris.lutece.portal.service.message.AdminMessage;
import fr.paris.lutece.portal.service.message.AdminMessageService;
import fr.paris.lutece.portal.service.security.SecurityTokenService;
import fr.paris.lutece.portal.service.template.AppTemplateService;
import fr.paris.lutece.portal.web.admin.PluginAdminPageJspBean;
import fr.paris.lutece.util.html.HtmlTemplate;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.http.HttpServletRequest;

/**
 *
 * SolrIndexerJspBean
 *
 */
@RequestScoped
@Named
public class SolrIndexerJspBean extends PluginAdminPageJspBean
{
    private static final long serialVersionUID = -817567539235503458L;
    ////////////////////////////////////////////////////////////////////////////
    // Constantes
    public static final String RIGHT_INDEXER = "SOLR_INDEX_MANAGEMENT";
    private static final String TEMPLATE_MANAGE_INDEXER = "admin/search/solr_manage_search_indexation.html";
    private static final String TEMPLATE_INDEXER_LOGS = "admin/search/solr_search_indexation_logs.html";
    private static final String MARK_LOGS = "logs";
    private static final String MARK_RUNNING = "running";
    private static final String MARK_COMMAND = "command";
    private static final String MARK_INDEXERS_LIST = "indexers_list";
    private static final String MARK_LOCK_INSTANCE = "lock_instance";
    private static final String MARK_LOCK_ORIGIN = "lock_origin";
    private static final String MARK_LOCK_SINCE = "lock_since";
    private static final String MARK_LOCK_ENDED = "lock_ended";
    private static final String MARK_LOCK_STATUS = "lock_status";
    private static final String MARK_LOCK_STALE = "lock_stale";
    private static final String MESSAGE_INDEXING_IN_PROGRESS = "search.solr.indexingLock.message.inProgress";

    public static final String JSP_VIEW_INDEXATION = "ViewSearchIndexation.jsp";
    private static final String METHOD_POST = "POST";

    @Inject
    private transient SolrIndexingTask _indexingTask;

    @Inject
    private transient SolrIndexingLockService _lockService;

    /**
     * Builds the model of the indexing screens from the indexing lock shared by the instances of the site, so that any
     * instance shows the run in progress, wherever it runs: its command, origin, instance, start and the end of its
     * journal (written at each heartbeat). The journal of a run of this instance is read in memory, fresher and
     * complete.
     *
     * @return the model
     */
    Map<String, Object> getModel( )
    {
        Map<String, Object> model = new HashMap<>( );
        SolrIndexingLock lock = _indexingTask.getRunningLock( );
        boolean bHeld = lock != null && lock.isHeld( );
        boolean bStale = bHeld && _lockService.isExpired( lock );
        boolean bRunning = ( bHeld && !bStale ) || _indexingTask.isRunning( );
        String strLogs = null;

        if ( bRunning && _indexingTask.isRunning( ) && ( lock == null || _indexingTask.isOwner( lock ) ) )
        {
            strLogs = _indexingTask.getLogs( );
        }
        else
            if ( lock != null )
            {
                strLogs = lock.getLogTail( );
            }

        model.put( MARK_LOGS, strLogs );
        model.put( MARK_RUNNING, bRunning );
        model.put( MARK_COMMAND, ( lock != null ) ? lock.getCommand( ) : null );
        if ( lock != null && lock.getOwnerInstance( ) != null )
        {
            Locale locale = ( getLocale( ) != null ) ? getLocale( ) : Locale.getDefault( );
            model.put( MARK_LOCK_INSTANCE, lock.getOwnerInstance( ) );
            model.put( MARK_LOCK_ORIGIN, I18nService.getLocalizedString( SolrIndexingOrigin.getLabelKey( lock.getOrigin( ) ), locale ) );
            model.put( MARK_LOCK_SINCE, SolrIndexingLockService.formatDate( lock.getStartedAt( ) ) );
            model.put( MARK_LOCK_ENDED, bHeld ? "" : SolrIndexingLockService.formatDate( lock.getEndedAt( ) ) );
            model.put( MARK_LOCK_STATUS, bHeld ? "" : lock.getLastStatus( ) );
        }
        model.put( MARK_LOCK_STALE, bStale );

        return model;
    }

    /**
     * Displays the indexing parameters
     *
     * @param request
     *            the http request
     * @return the html code which displays the parameters page
     */
    public String getIndexingProperties( HttpServletRequest request )
    {
        Map<String, Object> model = getModel( );
        model.put( MARK_INDEXERS_LIST, SolrIndexerService.getIndexers( ) );
        model.put( SecurityTokenService.MARK_TOKEN, getSecurityTokenService( ).getToken( request, TEMPLATE_MANAGE_INDEXER ) );

        HtmlTemplate template = AppTemplateService.getTemplate( TEMPLATE_MANAGE_INDEXER, getLocale( ), model );

        return getAdminPage( template.getHtml( ) );
    }

    /**
     * Displays the indexation progress
     *
     * @param request
     *            the http request
     * @return the html code which displays the parameters page
     */
    public String getIndexing( HttpServletRequest request )
    {
        Map<String, Object> model = getModel( );

        HtmlTemplate template = AppTemplateService.getTemplate( TEMPLATE_INDEXER_LOGS, getLocale( ), model );

        return getAdminPage( template.getHtml( ) );
    }

    /**
     * Starts the indexing posted by the request, in the background. The command is read and validated in the request
     * thread: an asynchronous thread can no longer read the request once the redirection is sent. Nothing is started
     * without a known command or while an indexing runs on any instance of the site (the indexing daemon or a manual
     * indexing): the administrator is then told which one, without waiting. The form is posted with the security token
     * of the indexing screen.
     *
     * @param request
     *            the http request
     * @return the url to redirect to: the progress page, or the message telling the indexing in progress
     * @throws AccessDeniedException
     *             if the request is not a POST or its security token is invalid
     */
    public String doIndexing( HttpServletRequest request ) throws AccessDeniedException
    {
        if ( !METHOD_POST.equalsIgnoreCase( request.getMethod( ) ) || !getSecurityTokenService( ).validate( request, TEMPLATE_MANAGE_INDEXER ) )
        {
            throw new AccessDeniedException( ERROR_INVALID_TOKEN );
        }
        SolrIndexingCommand command = SolrIndexingCommand.fromRequest( request );

        if ( _indexingTask.tryStart( command ) )
        {
            try
            {
                _indexingTask.run( command );
                logAdminAction( AccessLoggerConstants.EVENT_TYPE_ACTION, "solr.runIndexing", Map.of( "command", command.getName( ) ) );
            }
            catch( RuntimeException e )
            {
                _indexingTask.abort( e );
            }
            return JSP_VIEW_INDEXATION;
        }
        if ( command != null )
        {
            SolrIndexingLock lock = _indexingTask.getRunningLock( );
            if ( lock != null && lock.isHeld( ) )
            {
                Locale locale = ( getLocale( ) != null ) ? getLocale( ) : request.getLocale( );
                Object [ ] args = {
                        I18nService.getLocalizedString( SolrIndexingOrigin.getLabelKey( lock.getOrigin( ) ), locale ), lock.getCommand( ), lock.getOwnerInstance( ),
                        SolrIndexingLockService.formatDate( lock.getStartedAt( ) )
                };
                return AdminMessageService.getMessageUrl( request, MESSAGE_INDEXING_IN_PROGRESS, args, AdminMessage.TYPE_STOP );
            }
        }

        return JSP_VIEW_INDEXATION;
    }

}
