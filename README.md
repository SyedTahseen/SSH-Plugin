# SSH Manager

Save your servers once, then connect to them with one tap from Xed-Editor.

## Install

1. Download `ssh-manager.xed`.
2. In Xed, go to **Settings → Extensions → Install from storage** and pick the file.

## How to use

1. Tap the server icon in the top bar.
2. Tap **Add server** and enter the server address, your username, and a password or private key.
3. Tap a server to connect. A green dot shows which servers you are connected to.

To close its connections, edit or delete a server, tap the three dots next to it. **Close** appears while the server is connected.

## Files (SFTP)

Tap the folder icon next to a server to manage its files.

- Tap a folder to open it, or a file to edit it in Xed. Saving in Xed uploads it back.
- Long-press to select several items, then copy, cut, download or delete them.
- Use the three-dot menu to create, upload, sort or show hidden files.
- The first time, check the server's fingerprint and tap **Trust**.

## Good to know

- SFTP supports password and key sign-in. Servers that also ask for a one-time code are not supported.
- Copying files runs `cp` on the server, so it needs a server that allows commands.
- Copies of files you edit are kept inside Xed until you delete the server or uninstall SSH Manager.
- Uploads and downloads also show in Xed's task view, so you can follow or cancel them after leaving the Files screen.

- The first time you connect, a small SSH tool is downloaded, so you need internet.
- Your servers, passwords and private keys are saved in Xed's settings as plain text and are included in Xed's backups. Keep your backup file private.
- SSH Manager needs the community version of Xed-Editor (version 115 or newer).
