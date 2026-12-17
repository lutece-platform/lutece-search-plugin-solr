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

import jakarta.servlet.http.HttpServletRequest;

/**
 * The commands of the manual indexing screen. Each command is the name of the button that posts it.
 */
public enum SolrIndexingCommand
{
    /** Indexes the documents changed since the last indexing */
    INCREMENTAL( "incremental" ),
    /** Deletes the index and indexes every document */
    TOTAL( "total" ),
    /** Deletes the documents of this site from the index */
    DELETE( "del" );

    private final String _strName;

    SolrIndexingCommand( String strName )
    {
        _strName = strName;
    }

    /**
     * Returns the name of the command: the name of its button and the value shown by the logs template.
     *
     * @return the name
     */
    public String getName( )
    {
        return _strName;
    }

    /**
     * Reads the command posted by a request, in the order incremental, total, delete.
     *
     * @param request
     *            the request
     * @return the command, or null when the request posts none
     */
    public static SolrIndexingCommand fromRequest( HttpServletRequest request )
    {
        for ( SolrIndexingCommand command : values( ) )
        {
            if ( request.getParameter( command.getName( ) ) != null )
            {
                return command;
            }
        }

        return null;
    }
}
