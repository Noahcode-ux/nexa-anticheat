<div align="center">

# ⚡ NexaAC (Nexa AntiCheat) ⚡
### *The Ultimate Celestial Defense System for Minecraft Servers*

[![Version](https://img.shields.io/badge/Version-1.0.0-blueviolet.svg?style=for-the-badge)]()
[![Platform](https://img.shields.io/badge/Platform-Spigot%20%7C%20Paper%201.20.x--1.21.x-red.svg?style=for-the-badge)]()
[![Java](https://img.shields.io/badge/Java-17%2B-orange.svg?style=for-the-badge)]()
[![Build Status](https://img.shields.io/badge/Build-Success-brightgreen.svg?style=for-the-badge)]()

---

**NexaAC** is a modern, high-performance, asynchronous anti-cheat solution designed to protect competitive Minecraft networks. Engineered with zero-overhead physics calculations, advanced heuristics, and cinematic punishment sequences, NexaAC catches cheaters instantly while maintaining peak server tick rates.

[✨ Features](#-key-features) • [🎬 Judgment Strike](#-the-judgment-strike-ban-sequence) • [⚙️ Configuration](#-quick-setup) • [💬 Commands](#-commands--permissions)

</div>

---

## 🚀 Key Features

### 🛡️ Core Detection Suite
*   **Combat Analysis**: Multi-target checks, dynamic reach calculations, swing-miss heuristics, and click-pattern analysis to instantly halt TriggerBot, AimBots, and AutoClickers.
*   **Asynchronous Physics Engine**: Real-time validation of client-side movements (Speed, flyVertical, NoFall, Phase, and Scaffold) utilizing a light, fast thread-safe cache to avoid main-thread tick lag.
*   **Packet Integrity**: Deep scanning of incoming client packets to prevent Timer speedups and BadPackets spoofing.

### ❄️ Screeshare & Freeze mainframes
*   **Lockdown GUI**: Intercepts screenshare suspects and locks their inventory with a red glass barrier, forcing them to coordinate screenshares via Discord.
*   **Evacuation Defenses**: Automatically bans players who attempt to evade investigation by logging out while frozen.

### 🚨 Real-time Alerts & Discord Logging
*   **Staff Webhooks**: Pushes rich Discord embeds for bans, warnings, and bypass evasions directly to your administrative channels.
*   **Admin Review Queue**: Escalates flags to an active review countdown if moderators are online, allowing staff to manually approve or execute verdicts.

---

## 🎬 The "Judgment Strike" Ban Sequence

When a player is banned, **NexaAC** doesn't just kick them—it executes them with a celestial show:

```
[Ban Triggered] 
   └── ❄️ Freeze: Movement/inputs locked & screen flashes white.
   └── ⚡ Sky Crack: Cosmetic lightning strikes and deep thunder echoes.
   └── 💫 Beam of Light: A cylinder of celestial stars envelops the target.
   └── 🔨 Mace of Judgment: A massive hammer materializes and swings downward.
   └── 💥 Shatter: Target dissolves in an explosion of portal particles.
   └── [Connection Terminated]
```

---

## 📦 Quick Setup

### Prerequisites
*   Java **17+**
*   Spigot or Paper **1.20.x / 1.21.x**

### Installation
1.  Download the latest release jar from your builds.
2.  Drop `NexaAC-1.0.0.jar` into your server's `plugins/` directory.
3.  Restart the server to generate default configurations.
4.  Configure MySQL details and Discord webhook URLs inside `plugins/NexaAC/config.yml`.

---

## 💬 Commands & Permissions

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/nac review` | Open active staff review queue | `nexaac.admin` |
| `/nac freeze <player>` | Freeze/screenshare lock a player | `nexaac.admin` |
| `/nac unfreeze <player>` | Safely release a frozen player | `nexaac.admin` |
| `/nac approve <player>` | Dismiss active review flags | `nexaac.admin` |
| `/nac punish <player>` | Manually execute the Judgment Strike ban | `nexaac.admin` |
| `/nac reload` | Reload configuration files | `nexaac.admin` |

---

<div align="center">

*NexaAC is proudly built for competitive, fair, and high-performance gameplay.*  
**[Back to Top](#-nexaac-nexa-anticheat-)**

</div>
