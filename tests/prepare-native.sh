#!/usr/bin/env bash
# Synthetic inputs for cfg(test) only. No vehicle files or signing credentials.
set -eu
cd "$(dirname "$0")/.."
umask 077
bash identity.sh
dir=LIVI-main/native/crates/iap2-mfi/src/testdata
files=(ec-p256.pk8.pem ec-p256.pk8 rsa-1024.pk8.pem certificate.p7b.pem certificate.p7b)
if [[ -d "$dir" ]]; then
    for name in "${files[@]}"; do
        if [[ ! -s "$dir/$name" ]]; then
            echo "Incomplete testdata: $dir/$name. Move the incomplete directory aside and retry." >&2
            exit 1
        fi
    done
    exit 0
fi
# Publish the complete set together, keeping the PEM and DER values paired.
tmp=$(mktemp -d "$dir.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
(
    cd "$tmp"
    openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:prime256v1 -out ec-p256.pk8.pem
    openssl pkcs8 -topk8 -nocrypt -in ec-p256.pk8.pem -outform DER -out ec-p256.pk8
    # The existing legacy-format test asserts a 128-byte signature.
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:1024 -out rsa-1024.pk8.pem
    openssl req -new -x509 -key ec-p256.pk8.pem -subj '/CN=Purragan offline unit test' -days 1 -out test.crt
    openssl crl2pkcs7 -nocrl -certfile test.crt -out certificate.p7b.pem
    openssl pkcs7 -in certificate.p7b.pem -outform DER -out certificate.p7b
    rm test.crt
)
python3 -c 'import os,sys; os.rename(sys.argv[1],sys.argv[2])' "$tmp" "$dir"
