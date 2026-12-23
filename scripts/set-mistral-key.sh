#!/bin/sh
# Sends the Mistral API key held in the Mac's clipboard to the app on the connected phone.
# The key is never shown, nor written on this Mac.
set -eu
PKG=fr.hugoblanc.recorder

key=$(pbpaste)
case "$key" in
    '' | *[!A-Za-z0-9_-]*)
        echo "Le presse-papier ne contient pas une clé : copie-la seule, puis relance."
        exit 1
        ;;
esac
[ "${#key}" -ge 20 ] || { echo "Le contenu du presse-papier est trop court pour être une clé."; exit 1; }

printf '%s' "$key" | adb shell "run-as $PKG sh -c 'cat > files/mistral_key && chmod 600 files/mistral_key'"
echo "Clé enregistrée sur le téléphone (${#key} caractères)."
