#!/usr/bin/env bash
set -euox pipefail

#################################################

# sudo dscacheutil -flushcache
# sudo killall -HUP mDNSResponder
# nslookup ${DB_SERVER_NAME}.postgres.database.azure.com

DB_IP_ADDRESS=$(az network private-dns record-set list \
  --resource-group "${RG_NAME}" \
  --zone-name "privatelink.postgres.database.azure.com" \
  --query "[?name=='${DB_SERVER_NAME}'].aRecords[].ipv4Address" \
  -o tsv)

echo "[9/9] Creating database, schema, and role grants via Azure AD token"

export AZURE_AD_DB_OBJECT_IDS=$(az postgres flexible-server microsoft-entra-admin list \
  --resource-group "${RG_NAME}" \
  --server-name "${DB_SERVER_NAME}" \
  --query '[].objectId' -o tsv)
export PGUSER=$(az postgres flexible-server microsoft-entra-admin show \
          --resource-group "${RG_NAME}" \
          --server-name "${DB_SERVER_NAME}" \
          --object-id "${AZURE_AD_DB_OBJECT_IDS}" \
          --query name -o tsv)

export PGHOST=${DB_IP_ADDRESS} 
export PGPORT=5432
export PGDATABASE=postgres
export PGPASSWORD="$(az account get-access-token --resource https://ossrdbms-aad.database.windows.net --query accessToken --output tsv)" 

export PGPASSWORD="${PGPASSWORD}" \
psql "host=${PGHOST} dbname=postgres user=${PGUSER} sslmode=require" <<SQL
DO
$$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = '${DB_NAME}') THEN
    EXECUTE format('CREATE DATABASE %I', '${DB_NAME}');
  END IF;
END$$;

DO
$$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${IDENTITY_NAME}') THEN
    EXECUTE format('CREATE ROLE "%s" WITH LOGIN IN ROLE azure_ad_user', '${IDENTITY_NAME}');
  END IF;
END$$;

ALTER DATABASE ${DB_NAME} OWNER TO "${IDENTITY_NAME}";
SQL

export PGPASSWORD="${PGPASSWORD}" \
psql "host=${PGHOST} dbname=${DB_NAME} user=${PGUSER} sslmode=require" <<SQL
CREATE SCHEMA IF NOT EXISTS ${DB_SCHEMA};
ALTER SCHEMA ${DB_SCHEMA} OWNER TO "${IDENTITY_NAME}";

GRANT CONNECT ON DATABASE ${DB_NAME} TO "${IDENTITY_NAME}";
GRANT USAGE ON SCHEMA ${DB_SCHEMA} TO "${IDENTITY_NAME}";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA ${DB_SCHEMA} TO "${IDENTITY_NAME}";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA ${DB_SCHEMA} TO "${IDENTITY_NAME}";
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA ${DB_SCHEMA} TO "${IDENTITY_NAME}";

ALTER DEFAULT PRIVILEGES IN SCHEMA ${DB_SCHEMA} GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "${IDENTITY_NAME}";
ALTER DEFAULT PRIVILEGES IN SCHEMA ${DB_SCHEMA} GRANT USAGE, SELECT ON SEQUENCES TO "${IDENTITY_NAME}";
ALTER DEFAULT PRIVILEGES IN SCHEMA ${DB_SCHEMA} GRANT EXECUTE ON FUNCTIONS TO "${IDENTITY_NAME}";

ALTER ROLE "${IDENTITY_NAME}" SET search_path TO ${DB_SCHEMA},public;
SQL

echo "DB setup completed."
echo "DB HOST IP ADDRESS : ${PGHOST}"
echo "DB NAME            : ${DB_NAME}"
echo "DB SCHEMA          : ${DB_SCHEMA}"
echo "DB USER            : ${IDENTITY_NAME}"
echo "DB PASSWORD        : <Azure AD token>"
echo "HOW TO GET ACCESS TOKEN :  az account get-access-token --resource https://ossrdbms-aad.database.windows.net --query accessToken --output tsv"


# postgres=> \l
#                                               List of databases
#        Name        |     Owner      | Encoding |  Collate   |   Ctype    |         Access privileges         
# -------------------+----------------+----------+------------+------------+-----------------------------------
#  azure_maintenance | azuresu        | UTF8     | en_US.utf8 | en_US.utf8 | 
#  azure_sys         | azuresu        | UTF8     | en_US.utf8 | en_US.utf8 | 
#  postgres          | azure_pg_admin | UTF8     | en_US.utf8 | en_US.utf8 | 
#  template0         | azure_pg_admin | UTF8     | en_US.utf8 | en_US.utf8 | =c/azure_pg_admin                +
#                    |                |          |            |            | azure_pg_admin=CTc/azure_pg_admin
#  template1         | azure_pg_admin | UTF8     | en_US.utf8 | en_US.utf8 | =c/azure_pg_admin                +
#                    |                |          |            |            | azure_pg_admin=CTc/azure_pg_admin
# (5 rows)

# postgres=> SELECT usename,passwd FROM pg_shadow;

# ---------------------------------------+------------------------------------
#  azuresu                               | 
#  replication                           | 
#  shockedhare0                          | SCRAM-SHA-256$4096:EbV5ol+1p0RCFCs
#  tyoshio_#EXT#@tyoshio.onmicrosoft.com | 
# (4 rows)