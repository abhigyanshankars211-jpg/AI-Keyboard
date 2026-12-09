# Offline English Dictionary (US + UK)

This isolated engine is based on the confirmed working CI #417 commit. The existing keyboard service, Smart Reply, selected-message handling, Tools and preferences are not changed in this stage.

- Trie-based local dictionary with US and UK variants accepted together.
- Conservative correction API: lowercase ASCII words of at least four characters; exact words, mixed case and ambiguous candidates are preserved.
- The engine is not connected to the keyboard service yet. Runtime integration is a separate stage requiring regression tests against Smart Reply and Tools.
