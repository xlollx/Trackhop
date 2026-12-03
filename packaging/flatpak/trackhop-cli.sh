#!/bin/sh
# The command line in the Flatpak (docs/guide/cli.md), from outside the sandbox:
#   flatpak run --command=trackhop-cli io.github.xlollx.Trackhop status
# Same Java and jars as trackhop.sh, no window (so no GDK_BACKEND/SWT), the same data folder
# (~/.var/app/io.github.xlollx.Trackhop/data/trackhop) where it finds the running Trackhop's key.
exec /app/jre/bin/java -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -Xmx128m \
  -cp '/app/lib/trackhop/*' com.xlollx.songport.server.CliKt "$@"
