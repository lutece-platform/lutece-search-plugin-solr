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
package fr.paris.lutece.plugins.search.solr.service.daemon;

import fr.paris.lutece.plugins.search.solr.indexer.SolrIndexerService;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingCommand;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingLockService;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingOrigin;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingRun;
import fr.paris.lutece.portal.service.daemon.Daemon;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import fr.paris.lutece.portal.service.util.AppPropertiesService;

/**
 * The indexing daemon. It runs on every instance of a site: each turn takes the indexing lock shared by the instances,
 * and is skipped when another run holds it (the daemon of another instance, or a manual indexing). A skipped turn
 * leaves the pending incremental actions in the database, for the next turn.
 */
public class SolrIndexerDaemon extends Daemon
{
    private static final Logger LOGGER = LogManager.getLogger( );
    private static final String PROPRETY_SOLR_INCREMENTAL_INDEXING = "solr.daemon.indexer.incremental";

    /**
     * {@inheritDoc}
     */
    @Override
    public void run( )
    {
        SolrIndexingCommand command = AppPropertiesService.getPropertyBoolean( PROPRETY_SOLR_INCREMENTAL_INDEXING, true ) ? SolrIndexingCommand.INCREMENTAL
                : SolrIndexingCommand.TOTAL;
        SolrIndexingRun run = SolrIndexerService.startRun( SolrIndexingOrigin.DAEMON, command );

        if ( run == null )
        {
            String strSkipped = "Turn skipped: " + SolrIndexingLockService.describe( SolrIndexerService.getIndexingLock( ) );
            LOGGER.debug( "Solr indexer daemon - {}", strSkipped );
            setLastRunLogs( strSkipped );

            return;
        }
        setLastRunLogs( SolrIndexerService.processRun( run ) );
    }
}
