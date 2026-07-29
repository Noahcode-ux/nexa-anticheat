# 🔄 NexaAC Auto-Updater & Gist Manifest Guide

NexaAC includes a built-in asynchronous auto-updater that checks for new releases on startup and stages the new JAR automatically.

---

## 📋 The Update Manifest Format

The updater reads a simple JSON object containing version information and the direct download URL for the staged update JAR.

### Example JSON Manifest:
```json
{
  "version": "1.1.0",
  "download-url": "https://example.com/downloads/NexaAC-1.1.0.jar"
}
```

---

## 🌐 Hosting via GitHub Gist

GitHub Gists are a simple, free, and reliable way to host your update manifest:

1.  Go to [gist.github.com](https://gist.github.com).
2.  Name the file `nexaac-manifest.json`.
3.  Paste the manifest JSON contents (updated with your new version and compile/download link).
4.  Click **Create secret Gist** or **Create public Gist**.
5.  Click the **Raw** button on the Gist page.
6.  Copy the URL. It will look like this:
    ```
    https://gist.githubusercontent.com/username/gist_id/raw/nexaac-manifest.json
    ```

---

## ⚙️ Configuring NexaAC

Paste the raw Gist URL into your server's `plugins/NexaAC/config.yml`:

```yaml
updates:
  manifest-url: "https://gist.githubusercontent.com/username/gist_id/raw/nexaac-manifest.json"
```

---

## 🛠 Staging & Installation Flow

1.  **Check on Startup**: On server startup, NexaAC runs an asynchronous task fetching your Gist manifest.
2.  **Version Compare**: If the version in the manifest is higher than the current running version, an update is flagged.
3.  **Async Download**: NexaAC downloads the JAR from the `download-url` and saves it to:
    ```
    plugins/NexaAC/update/NexaAC.jar
    ```
4.  **Admin Notification**: Online administrators with permission `nexaac.update` will receive a notification when they join the server:
    > `[NexaAC] Update Available! A newer version (v1.1.0) has been staged for installation.`
5.  **Auto-apply**: On the next reload (`/reload`) or server restart, Spigot/Paper will automatically apply the new staged JAR from the update folder.
