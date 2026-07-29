# 💬 NexaAC Discord Bot Connection Setup Guide

NexaAC features a high-performance REST API that allows external Discord bots to query stats, view ban history, verify players, clear violations, approve reviews, and execute bans.

---

## 🛠 Step 1: Enable the REST API

Ensure the REST API is enabled in your `plugins/NexaAC/config.yml` file under the `api` configuration section:

```yaml
api:
  enabled: true
  port: 8080
  key: "" # Leave blank to auto-generate a secure key on first run
```

If the key is left empty, NexaAC will automatically generate a secure 32-character API key on startup and log it to your server console.

---

## 🔑 Step 2: Retrieve the API Key

You can check your API key status or rotate it directly in-game or via the console:

*   **View current details:** `/nac discord setup`
*   **Regenerate / Rotate the key:** `/nac apikey regenerate` (Owner-only)

---

## 🛰 Step 3: API Authentication & Header

The REST API utilizes HTTP Bearer token authentication. Every request sent from your Discord bot to the REST API must include the following header:

```http
Authorization: Bearer YOUR_API_KEY
```

> [!IMPORTANT]
> Make sure to replace `YOUR_API_KEY` with your actual rotated/generated key. The URL query parameter fallback (`?key=...`) is disabled for security reasons to prevent keys from leaking into web server access logs.

---

## 🧪 Step 4: Testing the Connection with curl

You can verify that your bot is able to authenticate and read stats from the API by executing a simple `curl` command:

```bash
curl -X GET http://localhost:8080/api/stats \
  -H "Authorization: Bearer YOUR_API_KEY"
```

### Example Response:
```json
{
  "online_players": 12,
  "active_checks": 18,
  "pending_reviews": 1,
  "frozen_players": 0
}
```

---

## 🤖 Step 5: Configure your Discord Bot

If you are using the official NexaAC Discord bot, locate its `config.json` file and update the following settings:

```json
{
  "api_url": "http://192.168.1.130:8080",
  "api_key": "YOUR_API_KEY",
  "bot_token": "YOUR_DISCORD_BOT_TOKEN",
  "guild_id": "YOUR_DISCORD_GUILD_ID",
  "ticket_category_name": "tickets",
  "staff_role_names": ["Admin", "Staff", "Moderator"]
}
```

Ensure the port and IP match your Minecraft server's host IP and the `api.port` set in `config.yml`.
