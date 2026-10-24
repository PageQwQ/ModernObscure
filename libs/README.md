# Build dependencies

The jars in this directory are **not** part of the repository. Obscure Tooltips
and Fragmentum are distributed under the Obscuria Modding License (OML), which
does not permit redistribution outside their official CurseForge/Modrinth pages.

Run the dependency fetcher from the repository root:

```bash
./scripts/fetch-deps.sh
```

It downloads the exact versions this branch was built against, verifies their
SHA-512 hashes, and writes them here with the filenames Gradle expects:

- `obscure_tooltips-fabric-1.21.1-4.2.5.jar`
- `obscure_tooltips-neoforge-1.21.1-4.2.5.jar`
- `fragmentum-fabric-1.21.1-5.0.0.jar`
- `fragmentum-neoforge-1.21.1-5.0.0.jar`

If you prefer to download manually, get the same files from the official
project pages and keep the filenames above. `libs/*.jar` is git-ignored.
