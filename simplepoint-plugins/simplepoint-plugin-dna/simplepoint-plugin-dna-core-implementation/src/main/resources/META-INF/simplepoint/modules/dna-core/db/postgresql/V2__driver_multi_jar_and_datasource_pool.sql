-- Extend dna-core JDBC driver definitions with Maven coordinates and multi-JAR dependency paths,
-- and extend datasource definitions with environment tag, read-only guard, and bounded pool overrides.
alter table simpoint_dna_jdbc_drivers
    add column if not exists maven_coordinates varchar(512),
    add column if not exists maven_repository_url varchar(1024),
    add column if not exists extra_jar_paths varchar(4000);

alter table simpoint_dna_jdbc_data_sources
    add column if not exists environment varchar(32),
    add column if not exists read_only boolean default false,
    add column if not exists max_pool_size integer,
    add column if not exists min_idle integer,
    add column if not exists connection_timeout_ms bigint,
    add column if not exists idle_timeout_ms bigint;
