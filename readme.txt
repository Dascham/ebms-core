EbMS Core

Main multi-module parent for common, core and plugin modules.

Build from repository root:

	mvn -f ebms-core/pom.xml -B clean install

Run everything (unit tests, integration tests and the two-adapter end-to-end
test; needs Docker; this is what CI runs):

	mvn -f ebms-core/pom.xml -B -T 1C clean verify -De2e

Without -De2e the same command runs everything except the end-to-end test.

Build only one module with dependencies:

	mvn -f ebms-core/pom.xml -pl <module-path> -am -B package

Examples:

	mvn -f ebms-core/pom.xml -pl core -am -B test
	mvn -f ebms-core/pom.xml -pl plugin/db/h2 -am -B verify

Notes:

- API changes in core can impact the server, cli and plugin modules.
- DB schema changes are new Flyway scripts per vendor under
	core/src/main/resources/db/migration/<vendor>/{default,strict}/; reflect SQL
	changes in the test resources under core/resources/test.
- For broader project docs, see https://eluinstra.github.io/ebms-admin/

Dependency Vulnerability Check:

The check is skipped by default (the root POM sets dependency-check.skip=true),
so normal builds need no -Ddependency-check.skip=true. To scan for known
vulnerabilities in dependencies, turn it on explicitly:

	mvn -f ebms-core/pom.xml -B dependency-check:aggregate -Ddependency-check.skip=false

The check fails if any vulnerability with CVSS score >= 7 (HIGH) is found.

Optional: Add NVD API key for faster updates (required for production CI/CD):

	mvn -f ebms-core/pom.xml -B dependency-check:aggregate -Ddependency-check.skip=false -Dnvd.api.key=YOUR_API_KEY

Configure API key in ~/.m2/settings.xml:

	<settings>
	  <properties>
	    <nvd.api.key>YOUR_API_KEY</nvd.api.key>
	  </properties>
	</settings>
