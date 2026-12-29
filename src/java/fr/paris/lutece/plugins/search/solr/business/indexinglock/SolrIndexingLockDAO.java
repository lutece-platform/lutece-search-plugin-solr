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

import fr.paris.lutece.portal.service.plugin.Plugin;
import fr.paris.lutece.portal.service.util.AppException;
import fr.paris.lutece.util.sql.DAOUtil;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * The indexing lock in native SQL. The database serialises the guarded UPDATE on the primary key row: of several
 * instances trying at the same time, exactly one sees a row count of 1.
 */
@ApplicationScoped
public class SolrIndexingLockDAO implements ISolrIndexingLockDAO
{
    private static final String SQL_QUERY_ACQUIRE = "UPDATE solr_indexing_lock SET owner_token = ?, owner_instance = ?, origin = ?, command = ?,"
            + " started_at = ?, heartbeat_at = ?, log_tail = NULL"
            + " WHERE lock_name = ? AND ( owner_token IS NULL OR heartbeat_at < ? )";
    private static final String SQL_QUERY_HEARTBEAT = "UPDATE solr_indexing_lock SET heartbeat_at = ? WHERE lock_name = ? AND owner_token = ?";
    private static final String SQL_QUERY_HEARTBEAT_WITH_LOGS = "UPDATE solr_indexing_lock SET heartbeat_at = ?, log_tail = ? WHERE lock_name = ? AND owner_token = ?";
    private static final String SQL_QUERY_RELEASE = "UPDATE solr_indexing_lock SET owner_token = NULL, heartbeat_at = ?, ended_at = ?, last_status = ?, log_tail = ?"
            + " WHERE lock_name = ? AND owner_token = ?";
    private static final String SQL_QUERY_SELECT = "SELECT lock_name, owner_token, owner_instance, origin, command, started_at, heartbeat_at, ended_at,"
            + " last_status, log_tail FROM solr_indexing_lock WHERE lock_name = ?";
    private static final String SQL_QUERY_INSERT = "INSERT INTO solr_indexing_lock ( lock_name ) VALUES ( ? )";

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean acquire( SolrIndexingLock lock, long lExpiredBefore, Plugin plugin )
    {
        if ( tryAcquire( lock, lExpiredBefore, plugin ) )
        {
            return true;
        }
        if ( load( lock.getLockName( ), plugin ) != null )
        {
            // held by another run
            return false;
        }
        createIfAbsent( lock.getLockName( ), plugin );

        return tryAcquire( lock, lExpiredBefore, plugin );
    }

    private boolean tryAcquire( SolrIndexingLock lock, long lExpiredBefore, Plugin plugin )
    {
        try ( DAOUtil daoUtil = new DAOUtil( SQL_QUERY_ACQUIRE, plugin ) )
        {
            int nIndex = 0;
            daoUtil.setString( ++nIndex, lock.getOwnerToken( ) );
            daoUtil.setString( ++nIndex, lock.getOwnerInstance( ) );
            daoUtil.setString( ++nIndex, lock.getOrigin( ) );
            daoUtil.setString( ++nIndex, lock.getCommand( ) );
            daoUtil.setLong( ++nIndex, lock.getStartedAt( ) );
            daoUtil.setLong( ++nIndex, lock.getStartedAt( ) );
            daoUtil.setString( ++nIndex, lock.getLockName( ) );
            daoUtil.setLong( ++nIndex, lExpiredBefore );
            daoUtil.executeUpdate( );

            return daoUtil.getReturnedRowCount( ) == 1;
        }
    }

    /**
     * Creates the lock row. Another instance may create it at the same time: the primary key rejects the second
     * insert, which is expected and not logged as an error. Any other SQL error is thrown.
     *
     * @param strLockName
     *            the lock name
     * @param plugin
     *            the plugin
     */
    private void createIfAbsent( String strLockName, Plugin plugin )
    {
        try ( DAOUtil daoUtil = new DAOUtil( SQL_QUERY_INSERT, plugin ) )
        {
            daoUtil.setString( 1, strLockName );
            if ( daoUtil.executeUpdateUnlessConstraintViolation( ) )
            {
                return;
            }
        }
        if ( load( strLockName, plugin ) == null )
        {
            // not a concurrent insert: without its row the lock would look held by another run for ever
            throw new AppException( "The row of the indexing lock " + strLockName + " cannot be created: its insert is refused by a constraint,"
                    + " written in the logs by the debug level of lutece.debug.sql.solr" );
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean heartbeat( String strLockName, String strOwnerToken, long lNow, String strLogTail, Plugin plugin )
    {
        try ( DAOUtil daoUtil = new DAOUtil( ( strLogTail != null ) ? SQL_QUERY_HEARTBEAT_WITH_LOGS : SQL_QUERY_HEARTBEAT, plugin ) )
        {
            int nIndex = 0;
            daoUtil.setLong( ++nIndex, lNow );
            if ( strLogTail != null )
            {
                daoUtil.setString( ++nIndex, strLogTail );
            }
            daoUtil.setString( ++nIndex, strLockName );
            daoUtil.setString( ++nIndex, strOwnerToken );
            daoUtil.executeUpdate( );

            return daoUtil.getReturnedRowCount( ) == 1;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean release( String strLockName, String strOwnerToken, long lNow, String strStatus, String strLogTail, Plugin plugin )
    {
        try ( DAOUtil daoUtil = new DAOUtil( SQL_QUERY_RELEASE, plugin ) )
        {
            int nIndex = 0;
            daoUtil.setLong( ++nIndex, lNow );
            daoUtil.setLong( ++nIndex, lNow );
            daoUtil.setString( ++nIndex, strStatus );
            daoUtil.setString( ++nIndex, strLogTail );
            daoUtil.setString( ++nIndex, strLockName );
            daoUtil.setString( ++nIndex, strOwnerToken );
            daoUtil.executeUpdate( );

            return daoUtil.getReturnedRowCount( ) == 1;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SolrIndexingLock load( String strLockName, Plugin plugin )
    {
        try ( DAOUtil daoUtil = new DAOUtil( SQL_QUERY_SELECT, plugin ) )
        {
            daoUtil.setString( 1, strLockName );
            daoUtil.executeQuery( );
            if ( !daoUtil.next( ) )
            {
                return null;
            }
            int nIndex = 0;
            SolrIndexingLock lock = new SolrIndexingLock( );
            lock.setLockName( daoUtil.getString( ++nIndex ) );
            lock.setOwnerToken( daoUtil.getString( ++nIndex ) );
            lock.setOwnerInstance( daoUtil.getString( ++nIndex ) );
            lock.setOrigin( daoUtil.getString( ++nIndex ) );
            lock.setCommand( daoUtil.getString( ++nIndex ) );
            lock.setStartedAt( daoUtil.getLong( ++nIndex ) );
            lock.setHeartbeatAt( daoUtil.getLong( ++nIndex ) );
            lock.setEndedAt( daoUtil.getLong( ++nIndex ) );
            lock.setLastStatus( daoUtil.getString( ++nIndex ) );
            lock.setLogTail( daoUtil.getString( ++nIndex ) );

            return lock;
        }
    }
}
