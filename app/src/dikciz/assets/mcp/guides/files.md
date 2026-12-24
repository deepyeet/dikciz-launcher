# Files

Use `fileList`, `fileRead`, `fileWrite` and `fileMkdir` through their discovered MCP tools or the same HTTP/WebSocket commands. Paths are absolute and access is limited by Android permissions granted to Frecency. File operations can reach shared storage (including `/sdcard/Frecency`) where permitted. The app's whole private folder (`/data/data/<package>` and `/data/user/<n>/<package>`, including `files/`, `databases/` and `shared_prefs/`) is closed to file commands: no read, write, list, copy, move, delete or search, through either spelling, `..` segments or symlinks, and no exceptions. Use the typed commands for private state. This does not sandbox a shell running as the app itself; an owner-granted shell keeps whatever its Android identity permits.

`fileList` uses `offset`, `limit` and `hasMore`; default 100 entries, maximum 500. Continue by the number returned. Directory mutation can change enumeration order.

`fileRead` returns base64 bytes, `nextOffset` and `eof`. Default chunk is 64 KiB, maximum 256 KiB. Continue at the acknowledged next offset. File downloads return actual bytes.

`fileWrite` takes `path`, `dataBase64`, optional `offset` and `overwrite`. Start at zero. Existing files are refused unless overwrite is explicitly intended. Later chunks must use the acknowledged `nextOffset`, equal to the current file size. Each decoded chunk is at most 256 KiB. Create parents first with `fileMkdir` and `parents: true`.

Do not construct shell commands from untrusted filenames to transfer bytes. The supplied CLI `upload` and `download` perform bounded HTTP transfers and report byte count and SHA-256.



## File management

`fileManage` (`frecency_file_manage`) accepts action and absolute path. `stat` returns metadata. `copy` copies one regular file to destination; `move` renames a file or directory to destination. Neither overwrites existing destinations. Moves across filesystems can fail explicitly.

`delete` removes one file or empty directory. Set recursive=true for a nonempty directory. It preflights the tree, refuses symbolic links and checks maximumEntries (default 10000, range 1..100000) before deleting. An external process can still change files during execution; recursive deletion is not a filesystem transaction.

`search` requires query, a literal case-insensitive name substring. It does not follow symbolic links. Use offset/limit to page matches, maximum 200 per page. maximumEntries bounds scanned entries; increase it or narrow the directory after file_tree_limit. Directory changes can affect enumeration between calls. The empty query matches every name.

The private folder above and the legacy credential record `remote-auth.json` in the shared tree (with its atomic backup/staging aliases) are denied through file commands, including canonical path aliases. Move/delete refuse any ancestor containing them, and search prunes them instead of scanning inside. Android still enforces filesystem access. This file-command restriction does not make an authorized privileged shell a sandbox.
