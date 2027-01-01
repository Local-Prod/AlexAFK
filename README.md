# AlexAFK 💤

<p align="center">
  <a href="https://papermc.io"><img src="https://img.shields.io/badge/Platform-Paper%20%2F%20Purpur-green.svg" alt="Platform" /></a>
  <a href="https://www.oracle.com/java/"><img src="https://img.shields.io/badge/Java-21%2B-blue.svg" alt="Java Version" /></a>
  <a href="https://papermc.io"><img src="https://img.shields.io/badge/API-1.21%2B-orange.svg" alt="API" /></a>
  <a href="https://maven.apache.org/"><img src="https://img.shields.io/badge/Build-Maven-blue.svg" alt="Build Tool" /></a>
</p>

<p align="center">
  AFK Arena and Automated Reward Management plugin for Minecraft (Paper 1.21+), designed for Alex Network.
</p>

---

## 🚀 Features

- 🏟️ **Multiple AFK Arenas**: Configure an unlimited number of cuboid AFK arenas with independent interval reward schedules.
- 🎁 **Interval Rewards**: Periodically execute console commands or send personalized messages to players based on active AFK time.
- 📺 **Interactive Actionbars & Titles**: Screen titles on entry/exit and real-time Actionbar countdowns to the next reward trigger.
- ✨ **Visual Arena Outlines**: Particle outline command to visualize arena cuboid boundaries in-game (`/alexafk outline`).
- 📋 **Audit Logging**: Dedicated logging of all awarded prizes to `rewards.log`.

---

## 📸 Preview

<p align="center">
  <img src="assets/screenshots/arena_outline.png" alt="AFK Arena Particle Outline" width="760" />
</p>
<p align="center">
  <img src="assets/screenshots/entry_title.png" alt="AFK Arena Entry Title" width="640" />
</p>
<p align="center">
  <img src="assets/screenshots/actionbar_timer.png" alt="Actionbar Countdown" width="420" />
  <br />
  <img src="assets/screenshots/reward_chat.png" alt="AFK Reward Chat" width="560" />
</p>

---

## 📜 Commands & Permissions

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/alexafk reload` | Reloads configuration and language files | `alexafk.admin` |
| `/alexafk outline <arena>` | Toggles particle boundary outlines for a specified arena | `alexafk.admin` |

---

## ⚙️ Configuration (`config.yml`)

```yaml
settings:
  debug: false
  log-reward-actions: true

arenas:
  main:
    enabled: true
    display-name: "&aMain AFK Arena"
    world: "world"
    pos1: "100, 64, 100"
    pos2: "120, 80, 120"
    rewards:
      "5m":
        log-name: "5 Minutes AFK"
        commands:
          - "console - eco give %player% 100"
          - "message - &aYou received $100 for spending 5 minutes in the AFK Arena!"
```

---

## 🛠️ Building

Requires **Java 21+** and **Maven**:

```bash
mvn clean package
```

The compiled artifact will be placed in `target/AlexAFK-1.2.0.jar`.
