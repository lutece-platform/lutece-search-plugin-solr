-- liquibase formatted sql
-- changeset solr:create_db_solr.sql
-- preconditions onFail:MARK_RAN onError:WARN
--
-- Table structure for table solr_facet
--
DROP TABLE IF EXISTS solr_fields;
CREATE TABLE solr_fields (
	id_field int AUTO_INCREMENT,
	name varchar(75) default NULL,
	label varchar(255) default NULL,
	description varchar(255) default NULL,
	is_facet boolean default false,
	enable_facet boolean default false,
	is_sort boolean default false,
	enable_sort boolean default false,
	default_sort boolean default false,
        weight FLOAT DEFAULT 0,
        facet_mincount INT DEFAULT 1,
        operator_type VARCHAR(30) DEFAULT 'OR',
	PRIMARY KEY (id_field)
);

DROP TABLE IF EXISTS solr_facet_intersection;
CREATE TABLE solr_facet_intersection (
	id_field1 int default NULL,
	id_field2 int default NULL
);

DROP TABLE IF EXISTS solr_indexer_action;
CREATE TABLE  solr_indexer_action (
  id_action int AUTO_INCREMENT,
  id_document varchar(255) NOT NULL,
  id_task int default 0 NOT NULL,
  type_ressource varchar(255) NOT NULL,
  id_portlet int default 0 NOT NULL,
  PRIMARY KEY (id_action)
);

-- changeset solr:create_db_solr-rev1.sql
-- preconditions onFail:MARK_RAN onError:WARN
-- comment the indexing lock shared by the instances of a site: the indexing daemon and the manual indexing take it
-- before they index, a run whose heartbeat is older than the lease is abandoned. Times are epoch milliseconds.
CREATE TABLE IF NOT EXISTS solr_indexing_lock (
  lock_name varchar(50) NOT NULL,
  owner_token varchar(64) default NULL,
  owner_instance varchar(255) default NULL,
  origin varchar(20) default NULL,
  command varchar(20) default NULL,
  started_at bigint default 0 NOT NULL,
  heartbeat_at bigint default 0 NOT NULL,
  ended_at bigint default 0 NOT NULL,
  last_status varchar(20) default NULL,
  log_tail varchar(4000) default NULL,
  PRIMARY KEY (lock_name)
);

-- changeset solr:create_db_solr-rev2.sql
-- preconditions onFail:MARK_RAN onError:WARN
-- precondition-sql-check expectedResult:0 SELECT COUNT(*) FROM solr_indexing_lock WHERE lock_name = 'indexing'
INSERT INTO solr_indexing_lock ( lock_name ) VALUES ( 'indexing' );
