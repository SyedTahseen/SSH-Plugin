#!/bin/bash

tmpfiles=()
cleanup() {
  if [ -n "${XSSH_STATE:-}" ]; then rm -f -- "$XSSH_STATE"; fi
  if [ -n "${XSSH_KEY_TEMP:-}" ] && [ -n "${XSSH_KEY:-}" ]; then rm -f -- "$XSSH_KEY"; fi
  if [ ${#tmpfiles[@]} -gt 0 ]; then rm -f -- "${tmpfiles[@]}"; fi
}
trap cleanup EXIT

say() { printf '\033[1;36m[ssh]\033[0m %s\n' "$*"; }
err() { printf '\033[1;31m[ssh]\033[0m %s\n' "$*" >&2; }
fail() {
  err "$*"
  printf '\n'
  read -r -p "Press Enter to close..." _
  exit 1
}

if ! command -v ssh >/dev/null 2>&1; then
  say "Installing openssh-client (first connection only)..."
  export DEBIAN_FRONTEND=noninteractive
  if ! { apt-get update -y && apt-get install -y --no-install-recommends openssh-client; }; then
    fail "Could not install openssh-client. Check your network connection and try again."
  fi
fi

opts=(
  -p "${XSSH_PORT:-22}"
  -o ServerAliveInterval=30
  -o ServerAliveCountMax=4
  -o StrictHostKeyChecking=accept-new
)

if [ "${XSSH_AUTH:-}" = "key" ]; then
  keysrc="${XSSH_KEY:-}"
  case "$keysrc" in "~"*) keysrc="$HOME${keysrc#\~}" ;; esac
  [ -f "$keysrc" ] || fail "Private key not found: ${keysrc:-<none>}"

  keycopy="$(mktemp /tmp/xed_ssh_key.XXXXXX)" || fail "Could not create a temporary key file."
  tmpfiles+=("$keycopy")
  cp -- "$keysrc" "$keycopy" && chmod 600 "$keycopy" || fail "Could not stage the private key."
  if [ -n "${XSSH_KEY_TEMP:-}" ]; then rm -f -- "$XSSH_KEY"; fi
  opts+=(-i "$keycopy" -o IdentitiesOnly=yes)
else
  opts+=(-o PubkeyAuthentication=no -o PreferredAuthentications=password,keyboard-interactive)
fi

if [ -n "${XSSH_STATE:-}" ]; then
  rm -f -- "$XSSH_STATE"
  opts+=(-o PermitLocalCommand=yes -o "LocalCommand=touch '$XSSH_STATE'")
fi

if [ -n "${XSSH_SECRET:-}" ]; then
  askpass="$(mktemp /tmp/xed_askpass.XXXXXX)" || fail "Could not create the askpass helper."
  tmpfiles+=("$askpass")
  cat >"$askpass" <<'ASKPASS'
#!/bin/sh
case "$1" in
  *[Pp]assword*|*[Pp]assphrase*)
    printf '%s\n' "$XSSH_SECRET"
    ;;
  *)
    printf '%s' "$1" >/dev/tty
    IFS= read -r answer </dev/tty
    printf '%s\n' "$answer"
    ;;
esac
ASKPASS
  chmod 700 "$askpass"
  export SSH_ASKPASS="$askpass" SSH_ASKPASS_REQUIRE=force
  opts+=(-o NumberOfPasswordPrompts=1)
fi

target="${XSSH_USER}@${XSSH_HOST}"
while true; do
  say "Connecting to ${target} (port ${XSSH_PORT:-22})..."
  ssh "${opts[@]}" -- "$target"
  code=$?
  if [ -n "${XSSH_STATE:-}" ]; then rm -f -- "$XSSH_STATE"; fi
  printf '\n'
  say "Connection closed (exit code ${code})."
  read -r -n 1 -p "Press Enter to reconnect, any other key to close... " key
  printf '\n'
  [ -z "$key" ] || break
done
