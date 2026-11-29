-- PostgreSQL initialization script
-- Creates separate databases for each microservice
-- Executed once when the postgres container is first created

\c postgres;

SELECT 'CREATE DATABASE projectdb'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'projectdb')\gexec

SELECT 'CREATE DATABASE auth_db'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'auth_db')\gexec

SELECT 'CREATE DATABASE medicine_db'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'medicine_db')\gexec

SELECT 'CREATE DATABASE order_db'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'order_db')\gexec
