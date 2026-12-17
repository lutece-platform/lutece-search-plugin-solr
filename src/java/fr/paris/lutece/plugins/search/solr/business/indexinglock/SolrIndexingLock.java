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

import java.io.Serializable;

/**
 * The row of the indexing lock shared by the instances of a site. While a run holds it, the owner token is set; once
 * released, the row keeps the description of the last run (instance, origin, command, times, status, end of its logs).
 * Times are epoch milliseconds, 0 when unknown.
 */
public class SolrIndexingLock implements Serializable
{
    private static final long serialVersionUID = 3427915472051936218L;

    private String _strLockName;
    private String _strOwnerToken;
    private String _strOwnerInstance;
    private String _strOrigin;
    private String _strCommand;
    private long _lStartedAt;
    private long _lHeartbeatAt;
    private long _lEndedAt;
    private String _strLastStatus;
    private String _strLogTail;

    /**
     * @return the name of the lock
     */
    public String getLockName( )
    {
        return _strLockName;
    }

    /**
     * @param strLockName
     *            the name of the lock
     */
    public void setLockName( String strLockName )
    {
        _strLockName = strLockName;
    }

    /**
     * @return the token of the run holding the lock, null when the lock is free
     */
    public String getOwnerToken( )
    {
        return _strOwnerToken;
    }

    /**
     * @param strOwnerToken
     *            the token of the run holding the lock
     */
    public void setOwnerToken( String strOwnerToken )
    {
        _strOwnerToken = strOwnerToken;
    }

    /**
     * @return the instance (host name and instance identifier) of the current or last run
     */
    public String getOwnerInstance( )
    {
        return _strOwnerInstance;
    }

    /**
     * @param strOwnerInstance
     *            the instance of the current or last run
     */
    public void setOwnerInstance( String strOwnerInstance )
    {
        _strOwnerInstance = strOwnerInstance;
    }

    /**
     * @return the origin of the current or last run (daemon, manual, api)
     */
    public String getOrigin( )
    {
        return _strOrigin;
    }

    /**
     * @param strOrigin
     *            the origin of the current or last run
     */
    public void setOrigin( String strOrigin )
    {
        _strOrigin = strOrigin;
    }

    /**
     * @return the command of the current or last run (incremental, total, del)
     */
    public String getCommand( )
    {
        return _strCommand;
    }

    /**
     * @param strCommand
     *            the command of the current or last run
     */
    public void setCommand( String strCommand )
    {
        _strCommand = strCommand;
    }

    /**
     * @return the start of the current or last run
     */
    public long getStartedAt( )
    {
        return _lStartedAt;
    }

    /**
     * @param lStartedAt
     *            the start of the current or last run
     */
    public void setStartedAt( long lStartedAt )
    {
        _lStartedAt = lStartedAt;
    }

    /**
     * @return the last heartbeat of the current run, or the end of the last one
     */
    public long getHeartbeatAt( )
    {
        return _lHeartbeatAt;
    }

    /**
     * @param lHeartbeatAt
     *            the last heartbeat
     */
    public void setHeartbeatAt( long lHeartbeatAt )
    {
        _lHeartbeatAt = lHeartbeatAt;
    }

    /**
     * @return the end of the last run, 0 while the first run is not ended
     */
    public long getEndedAt( )
    {
        return _lEndedAt;
    }

    /**
     * @param lEndedAt
     *            the end of the last run
     */
    public void setEndedAt( long lEndedAt )
    {
        _lEndedAt = lEndedAt;
    }

    /**
     * @return the status of the last ended run
     */
    public String getLastStatus( )
    {
        return _strLastStatus;
    }

    /**
     * @param strLastStatus
     *            the status of the last ended run
     */
    public void setLastStatus( String strLastStatus )
    {
        _strLastStatus = strLastStatus;
    }

    /**
     * @return the end of the logs of the current or last run
     */
    public String getLogTail( )
    {
        return _strLogTail;
    }

    /**
     * @param strLogTail
     *            the end of the logs of the current or last run
     */
    public void setLogTail( String strLogTail )
    {
        _strLogTail = strLogTail;
    }

    /**
     * @return true while a run holds the lock (its lease may have expired)
     */
    public boolean isHeld( )
    {
        return _strOwnerToken != null;
    }
}
