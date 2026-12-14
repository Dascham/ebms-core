#!/bin/sh
# Starts the embedded server (ebms-server fat jar) for manual testing against
# the manual test resources in this directory (ebms.wsdl, ebms.http, ...).
#
# Build the jar first:  mvn -B -f ebms-core/pom.xml -pl server -am install
# The jar bundles H2; ebms-server.properties in this directory selects an in-memory
# database. The api.soap/health connectors are property-driven:
# the -soap/-health CLI args are no-ops in nl.clockwork.ebms.server.embedded.startup.StartEmbedded.
EBMS_SERVER_JAR="${EBMS_SERVER_JAR:-ebms-server-2.21.0-SNAPSHOT.jar}"

java -Djavax.net.ssl.trustStore= \
  -Debms.jdbc.update=true \
  -Dapi.host=localhost \
  -Dapi.soap.enabled=true \
  -cp "$EBMS_SERVER_JAR" \
  nl.clockwork.ebms.server.embedded.startup.StartEmbedded
