#!/bin/bash
# Cho standby kết nối bằng giao thức replication
echo "host replication postgres all scram-sha-256" >> "$PGDATA/pg_hba.conf"
