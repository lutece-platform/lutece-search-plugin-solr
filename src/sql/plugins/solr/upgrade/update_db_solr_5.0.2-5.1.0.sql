-- liquibase formatted sql
-- changeset solr:update_db_solr_5.0.2-5.1.0.sql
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

-- changeset solr:update_db_solr_5.0.2-5.1.0-rev1.sql
-- preconditions onFail:MARK_RAN onError:WARN
-- precondition-sql-check expectedResult:0 SELECT COUNT(*) FROM solr_indexing_lock WHERE lock_name = 'indexing'
INSERT INTO solr_indexing_lock ( lock_name ) VALUES ( 'indexing' );
