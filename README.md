# Plugin solr

Replaces the default search engine of Lutece (Lucene) by a Solr server.

The configuration, the indexing lock shared by the instances and the logs are described in `src/site/xdoc/index.xml`.

## Pending indexing actions

Each change of a resource is kept in the table `solr_indexer_action` until it is indexed:

* A full indexing removes the actions that existed when it started. The ones created while it ran stay for the next incremental indexing, because their resource may have been read before the change.
* An action whose type has no indexer stays in the table, and a WARN gives the type: its plugin may be disabled for a while.
* A module can keep actions of its own in this table and process them itself: its `SolrIndexer` gives their types in `getTypesProcessedByModule()`. The incremental indexing leaves these actions there without any message.

To index documents from another plugin:

* `SolrIndexerService.write` logs the errors and does not throw them.
* `SolrIndexerService.writeOrFail` throws them, for a caller that has to do the update again. A document refused by Solr does not stop the next ones, the first refusal is thrown at the end.
