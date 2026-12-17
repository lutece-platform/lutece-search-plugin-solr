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

import java.util.UUID;

/**
 * One indexing run holding the indexing lock: its owner token, its journal and its lease state. The journal replaces
 * the static log buffer that each run used to reset: it belongs to this run only.
 */
public class SolrIndexingRun
{
    /** Status of a run ended without error */
    public static final String STATUS_OK = "OK";
    /** Status of a run ended on an error */
    public static final String STATUS_ERROR = "ERROR";
    /** Status of a run that lost the lock (its lease expired and another run took it) */
    public static final String STATUS_LOST = "LOST";

    private final String _strToken = UUID.randomUUID( ).toString( );
    private final SolrIndexingOrigin _origin;
    private final SolrIndexingCommand _command;
    private final long _lStartedAt;
    private final StringBuilder _sbJournal = new StringBuilder( );
    private long _lLastHeartbeat;
    private volatile boolean _bLost;
    private volatile boolean _bFailed;
    private volatile boolean _bReleased;

    /**
     * Constructor
     *
     * @param origin
     *            the origin
     * @param command
     *            the command
     * @param lStartedAt
     *            the start, epoch milliseconds
     */
    public SolrIndexingRun( SolrIndexingOrigin origin, SolrIndexingCommand command, long lStartedAt )
    {
        _origin = origin;
        _command = command;
        _lStartedAt = lStartedAt;
        _lLastHeartbeat = lStartedAt;
    }

    /**
     * @return the owner token of the run in the indexing lock
     */
    public String getToken( )
    {
        return _strToken;
    }

    /**
     * @return the origin
     */
    public SolrIndexingOrigin getOrigin( )
    {
        return _origin;
    }

    /**
     * @return the command
     */
    public SolrIndexingCommand getCommand( )
    {
        return _command;
    }

    /**
     * @return the start, epoch milliseconds
     */
    public long getStartedAt( )
    {
        return _lStartedAt;
    }

    /**
     * @return the journal of the run, appended by the indexing service and the indexers
     */
    public StringBuilder getJournal( )
    {
        return _sbJournal;
    }

    /**
     * Returns the end of the journal.
     *
     * @param nMaxLength
     *            the maximum length
     * @return at most the last nMaxLength characters of the journal
     */
    public String getJournalTail( int nMaxLength )
    {
        String strJournal = _sbJournal.toString( );

        return ( strJournal.length( ) <= nMaxLength ) ? strJournal : strJournal.substring( strJournal.length( ) - nMaxLength );
    }

    /**
     * @return the time of the last heartbeat written, epoch milliseconds
     */
    synchronized long getLastHeartbeat( )
    {
        return _lLastHeartbeat;
    }

    /**
     * @param lLastHeartbeat
     *            the time of the last heartbeat written
     */
    synchronized void setLastHeartbeat( long lLastHeartbeat )
    {
        _lLastHeartbeat = lLastHeartbeat;
    }

    /**
     * @return true once a heartbeat found the lock held by another run
     */
    public boolean isLost( )
    {
        return _bLost;
    }

    /**
     * Marks the lock as lost
     */
    void markLost( )
    {
        _bLost = true;
    }

    /**
     * Marks the run as ended on an error
     */
    public void markFailed( )
    {
        _bFailed = true;
    }

    /**
     * @return the status of the run
     */
    public String getStatus( )
    {
        if ( _bLost )
        {
            return STATUS_LOST;
        }
        return _bFailed ? STATUS_ERROR : STATUS_OK;
    }

    /**
     * Marks the run as released.
     *
     * @return false if it was already released
     */
    synchronized boolean markReleased( )
    {
        if ( _bReleased )
        {
            return false;
        }
        _bReleased = true;
        return true;
    }

    /**
     * @return true once the lock was released
     */
    public boolean isReleased( )
    {
        return _bReleased;
    }

    /**
     * Stops the run at a safe point when it lost the lock: another run now indexes.
     *
     * @throws IllegalStateException
     *             if the lock was lost
     */
    public void checkNotLost( )
    {
        if ( _bLost )
        {
            throw new IllegalStateException( "The solr indexing lock was taken over by another run: this run stops" );
        }
    }
}
