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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import fr.paris.lutece.test.mocks.MockHttpServletRequest;
import jakarta.enterprise.inject.Vetoed;

/**
 * The manual indexing: the command is read from the request before any asynchronous call, one indexing at a time,
 * the reservation released whatever happens. The bean is called directly, without the asynchronous interceptor: the
 * asynchronous run itself is proved by the e2e bench.
 */
public class SolrIndexingTaskTest
{
    /**
     * A task that records the commands it runs instead of calling Solr, and fails when asked to. Vetoed: not a
     * second bean of the type for the container of the other tests.
     */
    @Vetoed
    private static class RecordingTask extends SolrIndexingTask
    {
        private final List<SolrIndexingCommand> _listRun = new ArrayList<>( );
        private RuntimeException _failure;

        @Override
        protected String execute( SolrIndexingCommand command )
        {
            _listRun.add( command );
            if ( _failure != null )
            {
                throw _failure;
            }
            return "logs of " + command.getName( );
        }
    }

    @Test
    public void testCommandReadFromTheRequest( )
    {
        MockHttpServletRequest request = new MockHttpServletRequest( );
        assertNull( SolrIndexingCommand.fromRequest( request ), "no button posted" );

        request.addParameter( "unknown", "x" );
        assertNull( SolrIndexingCommand.fromRequest( request ), "unknown button" );

        request.addParameter( "del", "" );
        assertEquals( SolrIndexingCommand.DELETE, SolrIndexingCommand.fromRequest( request ) );

        MockHttpServletRequest total = new MockHttpServletRequest( );
        total.addParameter( "total", "Indexer" );
        assertEquals( SolrIndexingCommand.TOTAL, SolrIndexingCommand.fromRequest( total ) );

        MockHttpServletRequest incremental = new MockHttpServletRequest( );
        incremental.addParameter( "incremental", "Indexer" );
        assertEquals( SolrIndexingCommand.INCREMENTAL, SolrIndexingCommand.fromRequest( incremental ) );
    }

    @Test
    public void testNothingStartedWithoutCommand( )
    {
        RecordingTask task = new RecordingTask( );

        assertFalse( task.tryStart( null ) );
        assertFalse( task.isRunning( ) );
        assertNull( task.getCommand( ), "the state is not touched" );
        assertNull( task.getLogs( ) );
    }

    @Test
    public void testOneIndexingAtATime( )
    {
        RecordingTask task = new RecordingTask( );

        assertTrue( task.tryStart( SolrIndexingCommand.TOTAL ) );
        assertTrue( task.isRunning( ) );
        assertFalse( task.tryStart( SolrIndexingCommand.DELETE ), "a second click while the first runs" );
        assertEquals( SolrIndexingCommand.TOTAL, task.getCommand( ), "the command of the first click is kept" );

        task.run( SolrIndexingCommand.TOTAL );

        assertFalse( task.isRunning( ) );
        assertEquals( List.of( SolrIndexingCommand.TOTAL ), task._listRun );
        assertEquals( "logs of total", task.getLogs( ) );
        assertTrue( task.tryStart( SolrIndexingCommand.INCREMENTAL ), "free again once the first ended" );
    }

    @Test
    public void testReleasedAfterAFailure( )
    {
        RecordingTask task = new RecordingTask( );
        task._failure = new IllegalStateException( "solr down" );

        assertTrue( task.tryStart( SolrIndexingCommand.INCREMENTAL ) );
        task.run( SolrIndexingCommand.INCREMENTAL );

        assertFalse( task.isRunning( ) );
        assertTrue( task.getLogs( ).contains( "solr down" ), task.getLogs( ) );
        assertTrue( task.tryStart( SolrIndexingCommand.TOTAL ) );
    }

    @Test
    public void testReleasedWhenTheRunCannotBeSubmitted( )
    {
        RecordingTask task = new RecordingTask( );

        assertTrue( task.tryStart( SolrIndexingCommand.DELETE ) );
        task.abort( new IllegalStateException( "rejected" ) );

        assertFalse( task.isRunning( ) );
        assertTrue( task._listRun.isEmpty( ) );
        assertTrue( task.tryStart( SolrIndexingCommand.DELETE ) );
    }
}
