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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The indexing lock table is created by a new install (create script) and by the upgrade of an existing site with the
 * same columns, both idempotent: CREATE TABLE IF NOT EXISTS, and the lock row inserted only when it is missing.
 */
public class SolrIndexingLockScriptsTest
{
    private static final String CREATE_SCRIPT = "src/sql/plugins/solr/plugin/create_db_solr.sql";
    private static final String UPGRADE_SCRIPT = "src/sql/plugins/solr/upgrade/update_db_solr_5.1.0-5.1.1.sql";
    private static final Pattern CREATE_TABLE = Pattern.compile( "CREATE TABLE IF NOT EXISTS solr_indexing_lock \\((.*?)\\);", Pattern.DOTALL );
    private static final String GUARDED_INSERT = "-- precondition-sql-check expectedResult:0 SELECT COUNT(*) FROM solr_indexing_lock WHERE lock_name = 'indexing'\n"
            + "INSERT INTO solr_indexing_lock ( lock_name ) VALUES ( 'indexing' );";

    private static String read( String strPath ) throws IOException
    {
        return Files.readString( Path.of( strPath ), StandardCharsets.UTF_8 ).replace( "\r\n", "\n" );
    }

    private static String columns( String strScript )
    {
        Matcher matcher = CREATE_TABLE.matcher( strScript );
        assertTrue( matcher.find( ), "CREATE TABLE IF NOT EXISTS solr_indexing_lock is missing" );
        return matcher.group( 1 ).replaceAll( "\\s+", " " ).trim( );
    }

    @Test
    public void testSameTableForANewInstallAndAnUpgrade( ) throws IOException
    {
        String strCreate = read( CREATE_SCRIPT );
        String strUpgrade = read( UPGRADE_SCRIPT );

        assertEquals( columns( strCreate ), columns( strUpgrade ) );
        assertTrue( strCreate.contains( GUARDED_INSERT ), "the create script inserts the lock row once" );
        assertTrue( strUpgrade.contains( GUARDED_INSERT ), "the upgrade script inserts the lock row once" );
        assertTrue( strUpgrade.startsWith( "-- liquibase formatted sql\n" ) );
        assertTrue( strUpgrade.contains( "\n-- changeset solr:update_db_solr_5.1.0-5.1.1.sql\n" ) );
        assertTrue( strCreate.contains( "-- changeset solr:create_db_solr.sql\n" ), "the shipped changeset keeps its identity" );
    }
}
