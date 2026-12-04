#!/usr/bin/env bash
set -euo pipefail

JAVA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$JAVA_DIR"

echo "===== Building and testing Java implementation ====="
mvn clean package

echo "===== Checking shared SQL deployment files ====="
SQL_DIR="target/deployment/sql"

if [[ ! -f "$SQL_DIR/schema.sql" ]]; then
    echo "ERROR: schema.sql was not packaged."
    exit 1
fi

if [[ ! -f "$SQL_DIR/insert-sale.sql" ]]; then
    echo "ERROR: insert-sale.sql was not packaged."
    exit 1
fi

QUERY_COUNT="$(find "$SQL_DIR/queries" -maxdepth 1 -name '*.sql' | wc -l | tr -d ' ')"

if [[ "$QUERY_COUNT" != "5" ]]; then
    echo "ERROR: Expected 5 shared query files, found $QUERY_COUNT."
    exit 1
fi

echo "Found schema, insert statement, and all 5 query files."

echo "===== Preparing Lambda deployment package ====="
JAR_FILE="target/tlq-java-1.0.0.jar"

if [[ ! -f "$JAR_FILE" ]]; then
    echo "ERROR: Shaded JAR was not generated."
    exit 1
fi

cp "$JAR_FILE" "$SQL_DIR/../tlq-java.jar"

echo "===== Creating deployment ZIP ====="
(
    cd target/deployment
    zip -qr ../tlq-java-lambda.zip tlq-java.jar sql
)

echo "===== Package complete ====="
echo "ZIP: $JAVA_DIR/target/tlq-java-lambda.zip"
echo
unzip -l target/tlq-java-lambda.zip
