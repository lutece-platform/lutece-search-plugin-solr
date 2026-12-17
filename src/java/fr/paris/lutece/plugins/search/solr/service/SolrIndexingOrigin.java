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

/**
 * Who started an indexing run: the name is stored in the indexing lock and its label key is shown to the
 * administrators.
 */
public enum SolrIndexingOrigin
{
    /** The indexing daemon */
    DAEMON( "daemon" ),
    /** The manual indexing of the back office */
    MANUAL( "manual" ),
    /** A call of SolrIndexerService.processIndexing or processDel by another plugin */
    API( "api" );

    private static final String PREFIX_LABEL_KEY = "search.solr.indexingLock.origin.";

    private final String _strName;

    SolrIndexingOrigin( String strName )
    {
        _strName = strName;
    }

    /**
     * @return the name stored in the indexing lock
     */
    public String getName( )
    {
        return _strName;
    }

    /**
     * Returns the i18n key of the label of an origin stored in the indexing lock.
     *
     * @param strName
     *            the stored name
     * @return the label key, the one of the API origin for an unknown name
     */
    public static String getLabelKey( String strName )
    {
        for ( SolrIndexingOrigin origin : values( ) )
        {
            if ( origin._strName.equals( strName ) )
            {
                return PREFIX_LABEL_KEY + strName;
            }
        }
        return PREFIX_LABEL_KEY + API._strName;
    }
}
