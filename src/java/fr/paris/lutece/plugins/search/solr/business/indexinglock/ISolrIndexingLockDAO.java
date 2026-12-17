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

/**
 * The indexing lock shared by the instances of a site. Each statement is a single guarded UPDATE whose row count tells
 * whether it applied: it must run outside of any transaction, so that it is committed and visible to the other
 * instances at once.
 */
public interface ISolrIndexingLockDAO
{
    /**
     * Takes the lock when it is free or when the heartbeat of its holder is older than the expiry limit. Creates the
     * row when it is missing.
     *
     * @param lock
     *            the lock name, owner token, owner instance, origin, command and start time (also the first heartbeat)
     * @param lExpiredBefore
     *            a held lock whose heartbeat is older than this time is taken over
     * @param plugin
     *            the plugin
     * @return true if the lock is taken by this owner token
     */
    boolean acquire( SolrIndexingLock lock, long lExpiredBefore, Plugin plugin );

    /**
     * Renews the lease of a holder, and stores the end of its logs.
     *
     * @param strLockName
     *            the lock name
     * @param strOwnerToken
     *            the owner token
     * @param lNow
     *            the heartbeat time
     * @param strLogTail
     *            the end of the logs, null to keep the stored one
     * @param plugin
     *            the plugin
     * @return false if the lock is no longer held by this owner token
     */
    boolean heartbeat( String strLockName, String strOwnerToken, long lNow, String strLogTail, Plugin plugin );

    /**
     * Releases the lock if it is still held by this owner token, and records the end of the run.
     *
     * @param strLockName
     *            the lock name
     * @param strOwnerToken
     *            the owner token
     * @param lNow
     *            the end of the run
     * @param strStatus
     *            the status of the run
     * @param strLogTail
     *            the end of the logs of the run
     * @param plugin
     *            the plugin
     * @return false if the lock was not held by this owner token: nothing is changed
     */
    boolean release( String strLockName, String strOwnerToken, long lNow, String strStatus, String strLogTail, Plugin plugin );

    /**
     * Loads the lock row.
     *
     * @param strLockName
     *            the lock name
     * @param plugin
     *            the plugin
     * @return the row, or null when it does not exist yet
     */
    SolrIndexingLock load( String strLockName, Plugin plugin );
}
