#!/bin/bash
set -euo pipefail
umask 077
mkdir -p /tmp/film-role-demo
chmod 700 /tmp/film-role-demo

for user in student editor; do
  jar="/tmp/film-role-demo/$user.cookies"
  page=$(curl -fsSL -c "$jar" -b "$jar" http://localhost:8088/oauth2/authorization/keycloak)
  action=$(printf '%s\n' "$page" | sed -n 's/.*<form id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/\&amp;/\&/g')
  case "$action" in
    http://localhost:8085/realms/course/login-actions/*) ;;
    *) echo 'Не найдена форма входа' >&2; exit 1 ;;
  esac
  curl -fsSL -c "$jar" -b "$jar" --data-urlencode "username=$user"     --data-urlencode "password=$user" "$action" > /dev/null
  curl -fsS -b "$jar" -c "$jar" http://localhost:8088/bff/me |
    jq -e --arg user "$user" '.name == $user' > /dev/null
  csrf=$(curl -fsS -b "$jar" -c "$jar" http://localhost:8088/bff/csrf)
  printf '%s: %s\n' "$(jq -er .headerName <<< "$csrf")" "$(jq -er .token <<< "$csrf")"     > "/tmp/film-role-demo/$user.headers"
done

for client in service ops other; do
  curl -fsS http://localhost:8085/realms/course/protocol/openid-connect/token     --data-urlencode grant_type=client_credentials     --data-urlencode "client_id=course-$client-client"     --data-urlencode "client_secret=course-$client-secret" |
    jq -er '"Authorization: Bearer " + .access_token' > "/tmp/film-role-demo/$client.headers"
done
printf '%s\n' 'Сеансы student/editor и сервисные токены готовы в /tmp/film-role-demo'
