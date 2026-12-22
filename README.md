<p align="center">
  <img src="assets/banner.png" alt="KubePlaza Banner" width="100%" />
</p>

<p align="center">
  <img src="assets/logo.png" alt="KubePlaza Logo" width="140" />
</p>

<h1 align="center">KubePlaza</h1>

<p align="center">
  <strong>Ton propre serveur Minecraft Mini-Jeux façon Hypixel, prêt à héberger pour jouer entre potes !</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Minecraft-1.8.8%20%E2%80%94%201.21%2B-brightgreen?style=for-the-badge" alt="Minecraft 1.8.8 to 1.21+" />
  <img src="https://img.shields.io/badge/RAM-~800%20Mo-blue?style=for-the-badge" alt="RAM 800MB" />
  <img src="https://img.shields.io/badge/Open%20Source-MIT-orange?style=for-the-badge" alt="MIT License" />
  <img src="https://img.shields.io/badge/Self--Hosted-Pr%C3%AAt%20%C3%A0%20lancer-purple?style=for-the-badge" alt="Self-Hosted" />
</p>

---

> [!IMPORTANT]
> **Aucun serveur public n'est ouvert !**
> J'ai retiré mon serveur public, donc tu ne peux pas le rejoindre directement. À la place, je partage **tout le serveur en 100 % open-source** (maps, configs, resource packs et code source des plugins custom) pour que n'importe qui puisse lancer son propre petit « Hypixel maison » en 2 minutes et s'amuser entre potes !

---

## 🎮 Mini-Jeux inclus

Tout est déjà pré-configuré, relié au Lobby par des NPCs et une boussole de navigation :

| Mini-Jeu | Description |
| :--- | :--- |
| 🛏️ **BedWars** (1v1 & 4 équipes) | Protège ton lit, récolte fer/or/diamants/émeraudes et détruis les lits adverses (BedWars1058 pré-configuré). |
| 🏝️ **SkyWars** (Solo & 1v1) | Îles flottantes, coffres aléatoires, PvP nerveux et fin de partie automatique. |
| 🐺 **Loup-Garou de Thiercelieux** | Mode village style Squeezie (map officielle Cosii + **resource pack custom chargé automatiquement** sans rien héberger !). |
| ⛏️ **Mineral Contest** | Map Château : mine des minerais, sécurise les coffres au centre et ramène les points à ton équipe. |
| 🌉 **The Bridge** (+ Bridge Practice) | Marque des buts dans la base adverse en traversant le pont, avec un mode entraînement de pont dédié. |
| ⚔️ **Duels** | Combats 1v1 rapides en arène dédiée. |
| 🔥 **PvP FFA** | Arène mêlée générale pour s'échauffer entre deux parties. |
| 🪂 **The Dropper** | Saute dans le vide en évitant tous les obstacles jusqu'à l'eau. |
| 💧 **Dé à coudre** | Plonge dans le bassin sans toucher les blocs déjà posés — le dernier survivant gagne ! |
| 🏰 **Lobby complet** | Hub central avec **18 NPCs** interactifs, boussole, grappin/gadgets et **Jump / Parkour** chronométré. |

---

## ✨ Points forts techniques

- **Compatible 1.8.8 à 1.21+** grâce à **ViaVersion** (tes potes rejoignent avec la version qu'ils veulent).
- **Versions cracks acceptées** sans mot de passe (`online-mode=false`) + **skins fonctionnels** via **SkinsRestorer**.
- **Compatible clients moddés** (Fabric, Forge, Lunar, Feather, Badlion...) grâce au filtre de canaux custom intégré dans `ShaiHub`.
- **Ultra-léger** : tourne confortablement autour de **750 à 900 Mo de RAM** sur un petit VPS, un vieux PC ou un Raspberry Pi.
- **Resource pack Loup-Garou clé en main** : le pack est servi directement depuis la Release GitHub `v1.0.0`, aucun serveur web/Nginx nécessaire !

---

## 🚀 Installation en 3 commandes

### Prérequis
- **Java 17 ou 21** (OpenJDK)
- `git` et `curl` (ou `wget`)
- Ouvrir le port **`25565` (TCP)** si tes amis se connectent depuis Internet (ou utilisez Tailscale / Hamachi / Playit.gg).

### Lancer le serveur

```bash
# 1. Cloner le dépôt
git clone https://github.com/Dontbyshai/KubePlaza.git
cd KubePlaza

# 2. Télécharger et installer le serveur complet (maps + plugins + configs)
./scripts/setup.sh

# 3. Démarrer le serveur !
./scripts/start.sh
```

Une fois lancé, connecte-toi sur `localhost` (ou l'IP de ta machine) et donne-toi les droits admin dans la console du serveur :

```text
op TonPseudo
```

> 💡 **Astuce RAM** : par défaut le serveur démarre avec `512M` → `768M`. Tu peux ajuster facilement :
> ```bash
> RAM_MIN=1G RAM_MAX=2G ./scripts/start.sh
> ```

---

## 🕹️ Commandes utiles en jeu

| Commande | Action |
| :--- | :--- |
| `/lobby` ou `/hub` | Retourner instantanément au Lobby principal |
| `/lg` | Rejoindre / gérer une partie de Loup-Garou |
| `/mc` | Rejoindre / gérer une partie de Mineral Contest |
| `/bw` | Commandes BedWars (rejoindre, quitter, admin) |
| `/dac` | Rejoindre / gérer une partie de Dé à coudre |
| `/edit` | *(OP uniquement)* Activer le mode Créatif libre pour modifier les maps |
| `/skin <pseudo>` | Changer de skin en jeu (SkinsRestorer) |

---

## 🛠️ Modifier et recompiler les plugins custom

Le code source des 3 plugins custom est inclus dans `plugins-src/` :
- **`ShaiHub`** : Lobby, boussole, hotbar, scoreboard, jump chronométré, filtre clients moddés.
- **`ShaiMinigames`** : Loup-Garou, Mineral Contest, SkyWars, The Bridge, Bridge Practice, Duels, PvP FFA, Dropper, mode `/edit`.
- **`DeACoudre`** : Fork adapté du mini-jeu Dé à coudre.

Pour modifier le code et recompiler automatiquement (nécessite Maven `mvn` et d'avoir lancé le serveur une première fois) :

```bash
./scripts/build-plugins.sh
```

---

## 📁 Structure du dépôt

```text
KubePlaza/
├── assets/               # Logo et bannière du projet
├── plugins-src/          # Code source complet des 3 plugins custom (Java / Maven)
│   ├── ShaiHub/
│   ├── ShaiMinigames/
│   └── DeACoudre/
├── server-config/        # Fichiers de configuration de référence du serveur
├── scripts/
│   ├── setup.sh          # Télécharge et installe le bundle complet (Release v1.0.0)
│   ├── start.sh          # Lance PandaSpigot avec flags JVM G1GC optimisés
│   └── build-plugins.sh  # Recompile les 3 plugins custom
├── LICENSE               # Licence MIT
└── README.md
```

---

## 🙏 Crédits

Ce serveur n'existerait pas sans le travail incroyable de toute la communauté Minecraft :

- **[@Dontbyshai](https://github.com/Dontbyshai)** — Création du projet, assemblage complet, optimisation et développement des plugins custom (`ShaiHub`, `ShaiMinigames`, adaptations `DeACoudre`).
- **PandaSpigot** — Fork serveur Minecraft 1.8.8 ultra-optimisé.
- **BedWars1058** (Andrei1058) — Plugin BedWars.
- **ViaVersion** — Compatibilité multi-versions 1.8.8 → 1.21+.
- **SkinsRestorer** — Gestion des skins en mode offline/crack.
- **ZNPCsPlus** — NPCs interactifs du Lobby.
- **Leomelki, Shytoos & Cosii** — Inspiration Loup-Garou UHC/Thiercelieux, map du village et resource pack communautaire.
- **Synchroneyes** — Concept et map Château de Mineral Contest.
- **Bigre** — Map originale *The Dropper*.
- **Jielos** — Base open-source du plugin *Dé à coudre*.
- **HiveMC, Hypixel & Mister Cheesy** — Inspiration du Lobby et maps mini-jeux communautaires.

---

<p align="center">
  Amusez-vous bien entre potes ! 🎉 Si le projet te plaît, n'hésite pas à laisser une ⭐ sur le dépôt.
</p>
