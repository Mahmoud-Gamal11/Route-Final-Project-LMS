-- ==============================================================================
-- 01-create-users.sql
-- Creates isolated Oracle schemas/users for lms-service and notification-service
-- Target PDB: FREEPDB1
-- NOTE: Development passwords match .env.example. Rotate before production use.
-- ==============================================================================

ALTER SESSION SET CONTAINER = FREEPDB1;

-- Create LMS schema user
CREATE USER lms IDENTIFIED BY "ChangeMeLmsPassword123"
    DEFAULT TABLESPACE USERS
    TEMPORARY TABLESPACE TEMP
    QUOTA UNLIMITED ON USERS;

GRANT CREATE SESSION, CREATE TABLE, CREATE VIEW, CREATE SEQUENCE TO lms;

-- Create Notification schema user (strictly isolated, no cross-schema grants)
CREATE USER notify IDENTIFIED BY "ChangeMeNotifyPassword123"
    DEFAULT TABLESPACE USERS
    TEMPORARY TABLESPACE TEMP
    QUOTA UNLIMITED ON USERS;

GRANT CREATE SESSION, CREATE TABLE, CREATE VIEW, CREATE SEQUENCE TO notify;
