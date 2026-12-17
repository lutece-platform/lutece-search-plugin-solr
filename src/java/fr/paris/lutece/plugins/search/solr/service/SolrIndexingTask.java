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

import java.util.concurrent.atomic.AtomicBoolean;

import fr.paris.lutece.plugins.search.solr.indexer.SolrIndexerService;
import fr.paris.lutece.portal.service.util.AppLogService;
import jakarta.enterprise.concurrent.Asynchronous;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * The manual indexing launched from the back office. The caller reads and validates the command in the request thread,
 * calls {@link #tryStart(SolrIndexingCommand)}, then, when it returns true, {@link #run(SolrIndexingCommand)} through
 * the injected proxy: an asynchronous method called from this bean itself would run in the calling thread.
 * <p>
 * The state is kept per JVM: on a site with several instances, the progress page served by another instance shows no
 * indexing in progress. The asynchronous thread has no request context, as the indexing daemon.
 */
@ApplicationScoped
public class SolrIndexingTask
{
    private final AtomicBoolean _bRunning = new AtomicBoolean( false );
    private volatile SolrIndexingCommand _command;
    private volatile String _strLogs;

    /**
     * Reserves the indexing for a command. Only one manual indexing runs at a time.
     *
     * @param command
     *            the command, already validated
     * @return true if the indexing is reserved and {@link #run(SolrIndexingCommand)} must be called, false if an
     *         indexing is already running or the command is null
     */
    public boolean tryStart( SolrIndexingCommand command )
    {
        if ( command == null || !_bRunning.compareAndSet( false, true ) )
        {
            return false;
        }
        _command = command;

        return true;
    }

    /**
     * Runs a command reserved by {@link #tryStart(SolrIndexingCommand)}, then releases the reservation, whatever
     * happens.
     *
     * @param command
     *            the command
     */
    @Asynchronous
    public void run( SolrIndexingCommand command )
    {
        try
        {
            _strLogs = execute( command );
        }
        catch( Exception e )
        {
            _strLogs = e.toString( );
            AppLogService.error( "Error during solr indexation", e );
        }
        finally
        {
            _bRunning.set( false );
        }
    }

    /**
     * Releases a reservation whose {@link #run(SolrIndexingCommand)} could not be submitted.
     *
     * @param e
     *            the cause
     */
    public void abort( RuntimeException e )
    {
        _strLogs = e.toString( );
        AppLogService.error( "The solr indexation could not be started", e );
        _bRunning.set( false );
    }

    /**
     * Runs the indexing service for a command.
     *
     * @param command
     *            the command
     * @return the logs
     */
    protected String execute( SolrIndexingCommand command )
    {
        switch( command )
        {
            case INCREMENTAL:
                return SolrIndexerService.processIndexing( false );
            case TOTAL:
                return SolrIndexerService.processIndexing( true );
            case DELETE:
                return SolrIndexerService.processDel( );
            default:
                throw new IllegalArgumentException( "Unknown solr indexing command " + command );
        }
    }

    /**
     * @return true while a manual indexing is reserved or running
     */
    public boolean isRunning( )
    {
        return _bRunning.get( );
    }

    /**
     * @return the last command started, or null if none was started since the start of the application
     */
    public SolrIndexingCommand getCommand( )
    {
        return _command;
    }

    /**
     * @return the logs of the running indexing, or of the last one
     */
    public String getLogs( )
    {
        if ( !_bRunning.get( ) )
        {
            return _strLogs;
        }
        // null until the first indexing of the service; while the service waits for a daemon indexing, its logs
        StringBuilder sbLogs = SolrIndexerService.getSbLogs( );

        return ( sbLogs != null ) ? sbLogs.toString( ) : "";
    }
}
