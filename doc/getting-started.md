# Building, running, initializing and using mod-copycat

Mike Taylor, Index Data ApS.
mike@indexdata.com

<!-- md2toc -l 2 getting-started.md -->
* [Prerequisites](#prerequisites)
* [To build](#to-build)
* [Integration tests](#integration-tests)
* [To run](#to-run)
* [To initialize](#to-initialize)
* [To use](#to-use)

## Prerequisites

You need a 64-bit JDK 25 and Maven to build mod-copycat. Maven downloads
[yaz4j](https://github.com/indexdata/yaz4j) 2.0.0 from the configured Index Data
Maven repository. No SWIG, native yaz4j build, or bundled shared object is needed.

Tests and applications running outside Docker also need the 64-bit
[YAZ](https://www.indexdata.com/yaz) runtime library. On Ubuntu:

```sh
sudo apt install libyaz5 yaz
```

The tests also require `yaz-ztest` on `PATH` (provided by the `yaz` package).
They start it on free loopback ports and stop it when the test JVM exits.
Z39.50 tests use its dummy records and do not contact external catalogs.
A missing or failing test server fails the tests instead of skipping them.

If YAZ is installed outside the system library paths, set
`-Djava.library.path=/path/to/yaz/lib` when running Java. The Docker image builds
and includes YAZ 5.39.0 and its shared-library dependencies.

See GitHub Actions workflow [build.yml](../.github/workflows/build.yml) for
an automated example.

## To build

In the mod-copycat checkout:

```sh
mvn install
```

## Integration tests

`mvn verify` runs `CopyCatIT` after building the fat jar. It builds the repository's
Dockerfile and starts mod-copycat and PostgreSQL using Testcontainers. Docker must
be available. The tests check health, tenant installation and upgrade, profile
persistence, and YAZ connection handling without an external Z39.50 server.

To run only the container integration tests (without the unit tests or a local
YAZ runtime installation):

```sh
mvn -DskipTests package
mvn -Dit.test=CopyCatIT failsafe:integration-test failsafe:verify
```

The manual `misc/copycat-testing.sh` create/update commands also use `yaz-ztest`.
Start it with `yaz-ztest -S tcp:127.0.0.1:9999` before running the script.
Set `ZTEST_URL` if mod-copycat needs a different address to reach that server
(for example, when the module runs in Docker). The script creates and removes
its own test profile and requests one dummy record.

Set `TESTCONTAINERS_POSTGRES_IMAGE` to override the default `postgres:16-alpine`.
Use `mvn verify -DskipITs` to skip the container integration tests.

## To run

You must have PostgreSQL running. Set environment appropriately:

	$ export DB_HOST=localhost
	$ export DB_PORT=5432
	$ export DB_USERNAME=username
	$ export DB_PASSWORD=password
	$ export DB_DATABASE=database

With these set, you can run:

	$ java -jar target/mod-copycat-fat.jar

The fat JAR manifest enables native access for yaz4j when launched with
`java -jar`. For launches using a classpath (including an IDE), add
`--enable-native-access=ALL-UNNAMED` to the JVM options. Maven test JVMs are
already configured with this option.

## To initialize

In another terminal:

	$ curl -d'{"module_to":"foo","parameters":[{"key":"loadReference","value":"true"}]}' \
		-HX-Okapi-Tenant:diku -HContent-Type:application/json \
		-HX-Okapi-Url:http://localhost:8081 http://localhost:8081/_/tenant

This will initialize mod-copycat for tenant `diku` and load reference-data.

## To use

List all profiles:

    $ curl -HX-Okapi-Tenant:diku http://localhost:8081/copycat/profiles
	{
	  "profiles" : [ {
	    "id" : "f26df83c-aa25-40b6-876e-96852c3d4fd4",
	    "name" : "OCLC WorldCat",
	    "url" : "zcat.oclc.org/OLUCWorldCat",
	    "externalIdQueryMap" : "@attr 1=1211 $identifier",
	    "internalIdEmbedPath" : "999ff$i",
	    "createJobProfileId" : "d0ebb7b0-2f0f-11eb-adc1-0242ac120002",
	    "updateJobProfileId" : "91f9b8d6-d80e-4727-9783-73fb53e3c786",
	    "externalIdentifierType" : "439bfbae-75bc-4f74-9fc7-b2a2d47ce3ef",
	    "enabled" : true
	  }, {
	    "id" : "8594713d-4525-4cc7-b138-a07db4692c37",
	    "name" : "Library of Congress",
	    "url" : "lx2.loc.gov:210/LCDB",
	    "externalIdQueryMap" : "@attr 1=9 $identifier",
	    "internalIdEmbedPath" : "999ff$i",
	    "createJobProfileId" : "d0ebb7b0-2f0f-11eb-adc1-0242ac120002",
	    "updateJobProfileId" : "91f9b8d6-d80e-4727-9783-73fb53e3c786",
	    "targetOptions" : {
	      "preferredRecordSyntax" : "usmarc"
	    },
	    "externalIdentifierType" : "c858e4f2-2b6b-4385-842b-60732ee14abb",
	    "enabled" : false
	  } ],
	  "totalRecords" : 2
	}

We have two profiles as part of reference data, one for OCLC Worldcat and
another for Library of Congress LCDB.

OCLC Worldcat requires credentials to be given before it can be used.
Property `authentication` must be set for this profile before it can be used.

In this example, we will import a record from Library of Congress.

Use your favorite HTTP tool. Here okapi-curl is used:

    $ git clone https://github.com/MikeTaylor/okapi-curl

Set up tenant and URL for the remote backend by editing `.okapi`:

    $ vi ~/.okapi

Example values:

    $ cat ~/.okapi
    OKAPI_URL=https://folio-snapshot-okapi.dev.folio.org
    OKAPI_TENANT=diku

Login:

    $ okapi-curl login

Login will store token also in `~/.okapi`.

Obtain User ID for the user (that you used in login):

    $ okapi-curl /users?query=username%3D%3Duser | jq .users[0].id

Finally, we're ready to make an import. Replace userid - no quotes. We
import LC number `2004436018 `- title `Ole Lukøie`.

    $ okapi-curl /copycat/imports -HX-Okapi-User-Id:userid \
       -d'{"externalIdentifier":"2004436018","profileId":"8594713d-4525-4cc7-b138-a07db4692c37"}'
    {
      "externalIdentifier" : "2004436018",
      "internalIdentifier" : "fa6856d2-83cb-41fb-a5fa-0a32505c2cb4",
      "profileId" : "8594713d-4525-4cc7-b138-a07db4692c37"
    }

This reports that the the LCDB record with LCCN 2004436018 has been created
as a FOLIO instance with UUID fa6856d2-83cb-41fb-a5fa-0a32505c2cb4."
