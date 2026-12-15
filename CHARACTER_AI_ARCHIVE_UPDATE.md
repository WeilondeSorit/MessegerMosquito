# Character.AI archive integration update

## What changed

- Imported Character.AI conversations now appear in the main screen's **Recently opened** section after the conversation has been opened at least once.
- Recent rows distinguish **ЧЕЛОВЕК**, **OLLAMA**, and **CHARACTER.AI** conversations.
- The last read message number and last-opened timestamp for each Character.AI conversation are stored in the local SQLite archive database.
- Reopening a Character.AI conversation restores the saved message position.
- The three-dot menu in the Character.AI conversation list provides **Open**, **Rename**, **Continue with AI**, and **Delete from archive** actions.
- The message reader also has a **Continue with AI from this message** action. It transfers the conversation up to the currently displayed message.
- **Continue with AI** creates a separate Ollama chat, selects the requested local model, maps archived human messages to `user` and character messages to `assistant`, and adds a system instruction to continue in the character's voice.
- If a conversation has never been opened, the three-dot **Continue with AI** action transfers the complete archived dialogue. Otherwise it uses the saved read position.
- One-message Character.AI conversations can be deleted from the selected export using the archive screen's delete-short-chats action. The main screen's bulk cleanup also includes Character.AI archive conversations.
- Ordinary conversations with real people no longer show the AI continuation action. Existing messaging, call, SSH, Ollama, and Character.AI import functions remain in the project.

## Storage and migration

Character.AI reader metadata is stored locally in `character_export_reader.db`. The schema is upgraded from version 1 to version 2 by adding `is_human` to imported messages and creating `character_chat_state`; existing imported messages are preserved.

Deleting an archive conversation removes its messages from the app's local archive database. It does not modify the source JSON file that was originally imported.

## Important note about message roles

Character.AI exports that include the `is_human` flag are mapped using that flag. For older or nonstandard exports without it, role assignment falls back to alternating `user` / `assistant` messages.

## Build

Open the Android project in Android Studio or run:

```bash
./gradlew assembleDebug
```
