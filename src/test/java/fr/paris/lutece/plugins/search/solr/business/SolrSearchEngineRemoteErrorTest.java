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
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNERS OR CONTRIBUTORS BE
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
package fr.paris.lutece.plugins.search.solr.business;

import java.util.ArrayList;
import java.util.List;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.LogManager;
import java.lang.reflect.Field;

import jakarta.enterprise.inject.Vetoed;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrRequest;
import org.apache.solr.client.solrj.impl.BaseHttpSolrClient;
import org.apache.solr.common.util.NamedList;
import org.junit.jupiter.api.Test;

import fr.paris.lutece.portal.service.search.SearchEngineException;
import fr.paris.lutece.test.LuteceTestCase;
import fr.paris.lutece.test.mocks.MockHttpServletRequest;

/**
 * A query refused by Solr (for example a query field unknown to the schema: 400 « undefined field ») must not escape as a
 * runtime exception: the front office search answered 500 to every user.
 */
public class SolrSearchEngineRemoteErrorTest extends LuteceTestCase
{
    /** Solr client refusing every request, as Solr does for a query field missing from the schema */
    private static final class RefusingSolrClient extends SolrClient
    {
        private static final long serialVersionUID = 1L;
        private static int _nStatus = 400;

        @Override
        public NamedList<Object> request( SolrRequest<?> request, String collection )
        {
            throw new BaseHttpSolrClient.RemoteSolrException( "http://solr/solr/lutece", _nStatus, "undefined field e2e_unknown_s", null );
        }

        @Override
        public void close( )
        {
            // nothing to close
        }
    }

    /** Server service handing the refusing client (not a CDI bean: the test sets it by hand) */
    @Vetoed
    private static final class RefusingSolrServerService extends SolrServerService
    {
        @Override
        public SolrClient getSolrServer( )
        {
            return new RefusingSolrClient( );
        }
    }

    private SolrSearchEngine engineWithRefusingSolr( ) throws Exception
    {
        SolrSearchEngine engine = new SolrSearchEngine( );
        Field field = SolrSearchEngine.class.getDeclaredField( "_solrServerService" );
        field.setAccessible( true );
        field.set( engine, new RefusingSolrServerService( ) );
        return engine;
    }

    /**
     * Faceted search (the front office search page): empty result instead of an exception
     */
    @Test
    public void testFacetedSearchRefusedBySolrGivesAnEmptyResult( ) throws Exception
    {
        SolrFacetedResult result = engineWithRefusingSolr( ).getFacetedSearchResults( "test", null, null, null, 100, 1, 10, false );

        assertNotNull( result );
        assertTrue( result.getSolrSearchResults( ).isEmpty( ) );
        assertTrue( result.isQueryRefused( ) );
        assertFalse( result.isSearchUnavailable( ) );
    }

    /**
     * Solr behind a proxy in maintenance: the empty result is told apart from a search that matches nothing
     */
    @Test
    public void testFacetedSearchTellsThatSolrIsUnavailable( ) throws Exception
    {
        RefusingSolrClient._nStatus = 503;
        try
        {
            SolrFacetedResult result = engineWithRefusingSolr( ).getFacetedSearchResults( "test", null, null, null, 100, 1, 10, false );

            assertTrue( result.isSearchUnavailable( ) );
            assertFalse( result.isQueryRefused( ) );
        }
        finally
        {
            RefusingSolrClient._nStatus = 400;
        }
    }

    /**
     * Site search (SearchEngine of the core, page=search): the core is told that the query is refused
     */
    @Test
    public void testSiteSearchRefusedBySolrIsToldToTheCore( ) throws Exception
    {
        SolrSearchEngine engine = engineWithRefusingSolr( );

        SearchEngineException e = assertThrows( SearchEngineException.class, ( ) -> engine.getSearchResults( "test", new MockHttpServletRequest( ) ) );
        assertTrue( e.isQueryRefused( ) );
    }

    /**
     * Suggestions (autocomplete of the search box): empty list instead of an exception
     */
    @Test
    public void testSuggestionsRefusedBySolrGiveAnEmptyList( ) throws Exception
    {
        assertTrue( engineWithRefusingSolr( ).getSuggestions( "test" ).isEmpty( ) );
    }

    /**
     * A refused query is written once, without what the visitor typed nor the message of Solr
     */
    @Test
    public void testTheTextOfTheVisitorIsNeverWritten( ) throws Exception
    {
        SolrSearchEngine engine = engineWithRefusingSolr( );
        List<String> listLines = capture( "fr.paris.lutece.plugins.search.solr", ( ) -> {
            for ( int i = 0; i < 3; i++ )
            {
                engine.getGeolocSearchResults( "junitvisitortext", null, 10 );
            }
        } );

        assertTrue( listLines.stream( ).filter( line -> line.startsWith( "WARN" ) ).count( ) <= 1, "Written once: " + listLines );
        assertTrue( listLines.stream( ).noneMatch( line -> line.contains( "junitvisitortext" ) || line.contains( "undefined field" ) ), "No text: " + listLines );
    }

    private static List<String> capture( String strLogger, ThrowingRunnable action ) throws Exception
    {
        List<String> listLines = new ArrayList<>( );
        AbstractAppender appender = new AbstractAppender( "junit-capture", null, null, true, Property.EMPTY_ARRAY )
        {
            @Override
            public void append( LogEvent event )
            {
                listLines.add( event.getLevel( ) + " " + event.getMessage( ).getFormattedMessage( ) + ( event.getThrown( ) == null ? "" : " " + event.getThrown( ) ) );
            }
        };
        appender.start( );
        Logger logger = (Logger) LogManager.getLogger( strLogger );
        logger.addAppender( appender );
        try
        {
            action.run( );
        }
        finally
        {
            logger.removeAppender( appender );
        }
        return listLines;
    }

    private interface ThrowingRunnable
    {
        void run( ) throws Exception;
    }
}
