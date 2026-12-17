<%@ page errorPage="../../ErrorPage.jsp" %>

<%@page import="fr.paris.lutece.plugins.search.solr.web.SolrIndexerJspBean"%>

${ solrIndexerJspBean.init( pageContext.request, SolrIndexerJspBean.RIGHT_INDEXER ) }
${ pageContext.response.sendRedirect( solrIndexerJspBean.doIndexing( pageContext.request ) ) }