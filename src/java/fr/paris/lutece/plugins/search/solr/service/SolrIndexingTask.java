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

import fr.paris.lutece.plugins.search.solr.business.indexinglock.SolrIndexingLock;
import fr.paris.lutece.plugins.search.solr.indexer.SolrIndexerService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import jakarta.enterprise.concurrent.Asynchronous;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.spi.CDI;

/**
 * The manual indexing launched from the back office. The caller reads and validates the command in the request thread,
 * calls {@link #tryStart(SolrIndexingCommand)}, then, when it returns true, {@link #run(SolrIndexingCommand)} through
 * the injected proxy: an asynchronous method called from this bean itself would run in the calling thread.
 * <p>
 * {@link #tryStart(SolrIndexingCommand)} takes, in the request thread, the indexing lock shared by the instances of the
 * site: a manual indexing is refused at once while the daemon or a manual indexing runs on any instance. The state of
 * this bean is kept per JVM; the asynchronous thread has no request context, as the indexing daemon.
 */
@ApplicationScoped
public class SolrIndexingTask
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private final AtomicBoolean _bRunning = new AtomicBoolean( false );
    private volatile SolrIndexingCommand _command;
    private volatile SolrIndexingRun _run;
    private volatile String _strLogs;

    /**
     * Reserves the indexing for a command: takes the indexing lock shared by the instances of the site, without
     * waiting.
     *
     * @param command
     *            the command, already validated
     * @return true if the indexing is reserved and {@link #run(SolrIndexingCommand)} must be called, false if an
     *         indexing is already running on this instance or another one ({@link #getRunningLock()} describes it), or
     *         the command is null
     */
    public boolean tryStart( SolrIndexingCommand command )
    {
        if ( command == null || !_bRunning.compareAndSet( false, true ) )
        {
            return false;
        }
        SolrIndexingRun run;
        try
        {
            run = acquire( command );
        }
        catch( RuntimeException e )
        {
            _bRunning.set( false );
            throw e;
        }
        if ( run == null )
        {
            _bRunning.set( false );
            return false;
        }
        _run = run;
        _command = command;

        return true;
    }

    /**
     * Takes the indexing lock.
     *
     * @param command
     *            the command
     * @return the run, or null if another run holds the lock
     */
    protected SolrIndexingRun acquire( SolrIndexingCommand command )
    {
        return SolrIndexerService.startRun( SolrIndexingOrigin.MANUAL, command );
    }

    /**
     * @return the indexing lock, to describe the run that holds it after a refused {@link #tryStart(SolrIndexingCommand)}
     */
    public SolrIndexingLock getRunningLock( )
    {
        return SolrIndexerService.getIndexingLock( );
    }

    /**
     * Runs a command reserved by {@link #tryStart(SolrIndexingCommand)}, then releases the reservation and the
     * indexing lock, whatever happens.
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
            markFailed( );
            LOGGER.error( "Error during solr indexation", e );
        }
        finally
        {
            release( );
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
        markFailed( );
        LOGGER.error( "The solr indexation could not be started", e );
        release( );
    }

    private void markFailed( )
    {
        SolrIndexingRun run = _run;
        if ( run != null )
        {
            run.markFailed( );
        }
    }

    /**
     * Releases the indexing lock if the run did not, then the reservation.
     */
    private void release( )
    {
        SolrIndexingRun run = _run;
        try
        {
            if ( run != null && !run.isReleased( ) )
            {
                releaseLock( run );
            }
        }
        catch( RuntimeException e )
        {
            LOGGER.error( "The solr indexing lock could not be released: it expires with its lease", e );
        }
        finally
        {
            _bRunning.set( false );
        }
    }

    /**
     * Releases the indexing lock of a run.
     *
     * @param run
     *            the run
     */
    protected void releaseLock( SolrIndexingRun run )
    {
        CDI.current( ).select( SolrIndexingLockService.class ).get( ).release( run );
    }

    /**
     * Runs the indexing service for the reserved run.
     *
     * @param command
     *            the command
     * @return the logs
     */
    protected String execute( SolrIndexingCommand command )
    {
        return SolrIndexerService.processRun( _run );
    }

    /**
     * Tells whether the indexing lock is held by the manual run of this instance.
     *
     * @param lock
     *            the lock row
     * @return true if the owner token of the lock is the one of the current manual run
     */
    public boolean isOwner( SolrIndexingLock lock )
    {
        SolrIndexingRun run = _run;

        return run != null && lock != null && run.getToken( ).equals( lock.getOwnerToken( ) );
    }

    /**
     * @return true while a manual indexing is reserved or running on this instance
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
        SolrIndexingRun run = _run;
        if ( !_bRunning.get( ) || run == null )
        {
            return _strLogs;
        }

        return run.getJournal( ).toString( );
    }
}
