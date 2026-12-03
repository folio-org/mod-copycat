#!/bin/sh
H=http://localhost:9130
tenant=diku
curl -o /dev/null -s -Dout -HContent-Type:application/json -HX-Okapi-Tenant:$tenant -d'{"username":"diku_admin", "password": "admin"}' $H/authn/login 
T=`cat out|awk '/x-okapi-token/ {print $2}'`

# Start yaz-ztest on a host reachable by mod-copycat before using create/update:
#   yaz-ztest -S tcp:127.0.0.1:9999
# For a containerized module, set ZTEST_URL to that host's reachable address.
ZTEST_URL=${ZTEST_URL:-127.0.0.1:9999/Default}
sid=1 # yaz-ztest returns one dummy record for a numeric query of 1

# Create a test profile instead of using an external catalog's reference profile.
case $1 in
  create|update)
    profile=$(jq -n --arg url "$ZTEST_URL" '{name:"yaz-ztest",url:$url,externalIdQueryMap:"$identifier",internalIdEmbedPath:"999ff$i"}')
    pid=$(curl -fsS -H"X-Okapi-Token:$T" -HContent-Type:application/json \
      -d "$profile" "$H/copycat/profiles" | jq -er '.id') || exit 1
    trap 'curl -fsS -X DELETE -H"X-Okapi-Token:$T" "$H/copycat/profiles/$pid" >/dev/null' EXIT
    ;;
esac

# the instance that we'd like to create and update
iid=69640328-788e-43fc-9c3c-af39e243f3b7  # ABA Journal from mod-inventory-storage sample-data

case $1 in
  "update")
	curl -D err -o out -HX-Okapi-Token:$T -HContent-Type:application/json -d"{\"profileId\":\"$pid\",\"externalIdentifier\":\"$sid\",\"internalIdentifier\":\"$iid\"}" $H/copycat/imports
	;;
  "create")
	curl -D err -o out -HX-Okapi-Token:$T -HContent-Type:application/json -d"{\"profileId\":\"$pid\",\"externalIdentifier\":\"$sid\"}" $H/copycat/imports
	;;
  "query")
	if test -z "$2"; then
		curl -s -HX-Okapi-Token:$T "-HAccept:*/*" -HContent-Type:application/json "$H/instance-storage/instances?limit=1000"
	else
		curl -s -HX-Okapi-Token:$T "-HAccept:*/*" -HContent-Type:application/json "$H/instance-storage/instances?limit=1000&query=$2"
	fi
	;;
  "instance")
	curl -s -HX-Okapi-Token:$T "-HAccept:*/*" -HContent-Type:application/json "$H/instance-storage/instances/$iid"
	;;
  "jobProfiles")
	curl -s -HX-Okapi-Token:$T "-HAccept:*/*" -HContent-Type:application/json "$H/data-import-profiles/jobProfiles"
	;;
esac
