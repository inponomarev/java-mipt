#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
for i in {01..14}
do
   pushd slides${i}/src/main/asciidoc > /dev/null
   # not `po2txt -t`: it merges by plain string replacement and garbles units
   # that contain shorter units (see po2adoc.py)
   python3 ../../../../po2adoc.py lecture.adoc lecture${i}-en.po lecture-en.adoc
   popd > /dev/null
done
echo 'English adoc generation done'
