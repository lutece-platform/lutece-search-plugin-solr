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
package fr.paris.lutece.plugins.search.solr.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.search.solr.service.SolrIndexingCommand;
import fr.paris.lutece.plugins.search.solr.service.SolrIndexingTask;
import fr.paris.lutece.portal.service.admin.AccessDeniedException;
import fr.paris.lutece.portal.service.security.ISecurityTokenService;
import fr.paris.lutece.test.LuteceTestCase;
import fr.paris.lutece.test.mocks.MockHttpServletRequest;
import jakarta.enterprise.inject.Vetoed;
import jakarta.enterprise.inject.spi.CDI;

/**
 * The manual indexing is started only by a POST carrying the security token of the indexing screen.
 */
public class SolrIndexerJspBeanTest extends LuteceTestCase
{
    private static final String TOKEN_ACTION = "admin/search/solr_manage_search_indexation.html";

    /**
     * A task that records the commands started, without Solr.
     */
    @Vetoed
    private static class RecordingTask extends SolrIndexingTask
    {
        private final List<SolrIndexingCommand> _listRun = new ArrayList<>( );

        @Override
        protected String execute( SolrIndexingCommand command )
        {
            _listRun.add( command );
            return "";
        }
    }

    private static SolrIndexerJspBean bean( RecordingTask task ) throws ReflectiveOperationException
    {
        SolrIndexerJspBean bean = new SolrIndexerJspBean( );
        Field field = SolrIndexerJspBean.class.getDeclaredField( "_indexingTask" );
        field.setAccessible( true );
        field.set( bean, task );
        return bean;
    }

    private static MockHttpServletRequest request( String strMethod, boolean bToken )
    {
        MockHttpServletRequest request = new MockHttpServletRequest( );
        request.setMethod( strMethod );
        request.addParameter( "del", "" );
        if ( bToken )
        {
            request.addParameter( "token", CDI.current( ).select( ISecurityTokenService.class ).get( ).getToken( request, TOKEN_ACTION ) );
        }
        return request;
    }

    @Test
    public void testRefusedWithoutToken( ) throws Exception
    {
        RecordingTask task = new RecordingTask( );

        assertThrows( AccessDeniedException.class, ( ) -> bean( task ).doIndexing( request( "POST", false ) ) );
        assertEquals( List.of( ), task._listRun );
    }

    @Test
    public void testRefusedInGet( ) throws Exception
    {
        RecordingTask task = new RecordingTask( );

        assertThrows( AccessDeniedException.class, ( ) -> bean( task ).doIndexing( request( "GET", true ) ) );
        assertEquals( List.of( ), task._listRun );
    }

    @Test
    public void testPostWithTokenStarts( ) throws Exception
    {
        RecordingTask task = new RecordingTask( );

        bean( task ).doIndexing( request( "POST", true ) );

        assertEquals( List.of( SolrIndexingCommand.DELETE ), task._listRun );
    }
}
