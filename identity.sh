#!/bin/bash
set -eu
umask 077
dir=LIVI-main/native/crates/livi-aa/src
if [[ ! -f "$dir/hu-key.pem" && ! -f "$dir/hu-cert.pem" ]]; then
  openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj /CN=Purragan -keyout "$dir/hu-key.pem" -out "$dir/hu-cert.pem" 2>/dev/null
fi
test -s "$dir/hu-key.pem"
test -s "$dir/hu-cert.pem"
