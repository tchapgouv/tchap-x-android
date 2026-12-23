#!/bin/bash

# 0. Parsing des arguments
FROM_ARG=""
RUN_ID_ARG=""
WITH_TEST_LOGIN_FROM_CLASSIC=0

usage() {
    echo "Usage: $0 [--from <étape>] [--run-id <timestamp>] [--with-test-login-from-classic]"
    echo ""
    echo "Options :"
    echo "  -f, --from <étape>              Reprend les tests à partir de l'étape indiquée (numéro ou nom),"
    echo "                                  sans redémarrer l'émulateur s'il tourne déjà ni effacer les données de l'app."
    echo "                                  Supporte aussi la notation pointée pour de futures sous-étapes (ex: 4.2)."
    echo "  --run-id <timestamp>            Réutilise le timestamp (runId) fourni sur les messages"
    echo "                                  au lieu d'en générer un nouveau (utile pour reprendre un test)."
    echo "  --with-test-login-from-classic  Active les étapes optionnelles 6 (relogin) et 7 (logout2)."
    echo "  -h, --help                      Affiche cette aide."
    echo ""
    echo "Étapes disponibles dans .maestro/allTests.yaml :"
    echo "  1 | init      : Initialisation (addMedia + lancement à froid)"
    echo "  2 | login     : Première connexion"
    echo "  3 | settings  : Paramètres"
    echo "  4 | roomList  : Liste des salons, timeline, création/suppression de salons & DM"
    echo "  5 | logout    : Première déconnexion"
    echo "  6 | relogin   : Utiliser un autre compte + deuxième connexion (optionnel, via --with-test-login-from-classic)"
    echo "  7 | logout2   : Deuxième déconnexion (optionnel, via --with-test-login-from-classic)"
}

while [ $# -gt 0 ]; do
    case "$1" in
        -f|--from)
            if [ -z "${2:-}" ]; then
                echo "❌ ERREUR : L'option $1 attend un argument."
                echo ""
                usage
                exit 1
            fi
            FROM_ARG="$2"
            shift 2
            ;;
        --from=*)
            FROM_ARG="${1#*=}"
            shift
            ;;
        --run-id)
            if [ -z "${2:-}" ]; then
                echo "❌ ERREUR : L'option $1 attend un argument."
                echo ""
                usage
                exit 1
            fi
            RUN_ID_ARG="$2"
            shift 2
            ;;
        --run-id=*)
            RUN_ID_ARG="${1#*=}"
            shift
            ;;
        --with-test-login-from-classic)
            WITH_TEST_LOGIN_FROM_CLASSIC=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "❌ ERREUR : Option inconnue '$1'."
            echo ""
            usage
            exit 1
            ;;
    esac
done

START_STEP="1"
if [ -n "$FROM_ARG" ]; then
    FROM_LOWER=$(printf '%s' "$FROM_ARG" | tr '[:upper:]' '[:lower:]')
    case "$FROM_LOWER" in
        1|init)     START_STEP="1" ;;
        2|login)    START_STEP="2" ;;
        3|settings) START_STEP="3" ;;
        4|roomlist) START_STEP="4" ;;
        5|logout)   START_STEP="5" ;;
        6|relogin)  START_STEP="6" ;;
        7|logout2)  START_STEP="7" ;;
        *)
            # Supporte la notation pointée pour de futures sous-étapes (ex: 4.2, 4.3.1)
            if [[ "$FROM_ARG" =~ ^[1-7](\.[1-9][0-9]*)*$ ]]; then
                START_STEP="$FROM_ARG"
            else
                echo "❌ ERREUR : Étape invalide '$FROM_ARG'."
                echo ""
                usage
                exit 1
            fi
            ;;
    esac
fi

START_MAJOR="${START_STEP%%.*}"
IS_RESUME=0
if [ "$START_MAJOR" -gt 1 ] || [[ "$START_STEP" == *.* ]]; then
    IS_RESUME=1
fi

if [ "$START_MAJOR" -ge 6 ] && [ "$WITH_TEST_LOGIN_FROM_CLASSIC" -eq 0 ]; then
    echo "ℹ️ Étape $START_STEP demandée : activation automatique de --with-test-login-from-classic."
    WITH_TEST_LOGIN_FROM_CLASSIC=1
fi

# 1. Vérification des variables d'environnement
ENV_FILE=".maestro/.env"

# On se place à la racine du projet si on lance le script depuis le dossier scripts
cd "$(dirname "$0")/../.." || exit 1

if [ ! -f "$ENV_FILE" ]; then
    echo "❌ ERREUR : Le fichier $ENV_FILE est introuvable."
    echo "   Veuillez créer ce fichier sur le modèle suivant :"
    echo "   MAESTRO_APP_ID=\"fr.gouv.tchap.android.x.dev.debug\""
    echo "   MAESTRO_APP_NAME=\"Tchap dev dbg\""
    echo "   MAESTRO_USERNAME=\"votre_user\""
    echo "   MAESTRO_PASSWORD=\"votre_mdp\""
    echo "   MAESTRO_RECOVERY_KEY=\"votre_cle\""
    echo "   MAESTRO_ROOM_NAME=\"MyRoom\""
    echo "   MAESTRO_INVITEE1_MXID=\"user2\""
    echo "   MAESTRO_INVITEE2_MXID=\"user3\""
    echo "   MAESTRO_TOTP_SECRET=\"JBSWY3DPEHPK3PXP\""
    echo "   MAESTRO_SPACE_NAME=\"Un Espace de Test\""
    echo "   MAESTRO_SPACE_DESCRIPTION=\"Ceci est un Espace de Test\""
    exit 1
fi

echo "📄 Lecture des variables depuis $ENV_FILE..."
# Charger les variables du fichier (set -a permet de les exporter automatiquement)
set -a
# shellcheck source=/dev/null
source "$ENV_FILE"
set +a

# Liste des variables obligatoires
REQUIRED_VARS=(
    "MAESTRO_APP_ID"
    "MAESTRO_APP_NAME"
    "MAESTRO_USERNAME"
    "MAESTRO_PASSWORD"
    "MAESTRO_RECOVERY_KEY"
    "MAESTRO_ROOM_NAME"
    "MAESTRO_INVITEE1_MXID"
    "MAESTRO_INVITEE2_MXID"
    "MAESTRO_TOTP_SECRET"
    "MAESTRO_SPACE_NAME"
    "MAESTRO_SPACE_DESCRIPTION"
)

MISSING_VARS=0
for var in "${REQUIRED_VARS[@]}"; do
    if [ -z "${!var}" ]; then
        echo "❌ ERREUR : La variable $var est manquante ou vide dans $ENV_FILE."
        MISSING_VARS=1
    fi
done

if [ $MISSING_VARS -eq 1 ]; then
    echo "Arrêt du script en raison de variables manquantes."
    exit 1
fi

# 2. Recherche et démarrage de l'émulateur
RUNNING_DEVICE=""
if [ "$IS_RESUME" -eq 1 ]; then
    RUNNING_DEVICE=$(adb devices 2>/dev/null | awk 'NR>1 && $2=="device" {print $1; exit}')
fi

if [ -n "$RUNNING_DEVICE" ]; then
    echo "📱 Émulateur/appareil déjà démarré détecté ($RUNNING_DEVICE), réutilisation de l'instance en cours..."
else
    echo "🔍 Recherche des émulateurs disponibles..."
    EMULATOR_CMD="$HOME/Library/Android/sdk/emulator/emulator"
    AVDS=()
    while IFS= read -r avd; do
        if [ -n "$avd" ]; then
            AVDS+=("$avd")
        fi
    done < <("$EMULATOR_CMD" -list-avds)
    NUM_AVDS=${#AVDS[@]}

    if [ $NUM_AVDS -eq 0 ]; then
        echo "❌ Aucun émulateur trouvé. Veuillez en créer un dans Android Studio."
        exit 1
    elif [ $NUM_AVDS -eq 1 ]; then
        SELECTED_AVD="${AVDS[0]}"
        read -p "Un seul émulateur trouvé ($SELECTED_AVD). Appuyez sur Entrée pour le démarrer... "
    else
        echo "Émulateurs disponibles :"
        for i in "${!AVDS[@]}"; do
            echo "$((i+1)). ${AVDS[$i]}"
        done
        
        while true; do
            read -p "Quel émulateur voulez-vous utiliser ? (Entrez un numéro de 1 à $NUM_AVDS) : " CHOIX
            if [[ "$CHOIX" =~ ^[0-9]+$ ]] && [ "$CHOIX" -ge 1 ] && [ "$CHOIX" -le "$NUM_AVDS" ]; then
                SELECTED_AVD="${AVDS[$((CHOIX-1))]}"
                break
            else
                echo "Choix invalide. Veuillez réessayer."
            fi
        done
    fi

    echo "📱 Démarrage de l'émulateur $SELECTED_AVD en arrière-plan..."
    $EMULATOR_CMD -avd "$SELECTED_AVD" > /dev/null 2>&1 &

    echo "⏳ Attente que l'émulateur soit complètement démarré (cela peut prendre un moment)..."
    adb wait-for-device
    while [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != "1" ]; do
        sleep 1
    done
fi

# 3. Configuration de l'environnement de test
echo "⚙️ Initialisation de l'environnement de test..."

echo "⌨️ Configuration du clavier..."
adb shell settings put secure spell_checker_enabled 0
adb shell settings put secure show_ime_with_hard_keyboard 1 

if [ "$IS_RESUME" -eq 1 ]; then
    echo "⏩ Mode reprise (étape $START_STEP) : conservation des données et de la session de l'application."
else
    echo "🧹 Nettoyage de l'application (clearState)..."
    adb shell pm clear "$MAESTRO_APP_ID" > /dev/null 2>&1

    echo "🌍 Configuration de la langue..."
    API_LEVEL=$(adb shell getprop ro.build.version.sdk | tr -d '\r')

    if [[ "$API_LEVEL" =~ ^[0-9]+$ ]] && [ "$API_LEVEL" -ge 33 ]; then
        echo "📱 Android 13+ (API $API_LEVEL) détecté. Changement de la langue de l'application en français..."
        adb shell cmd locale set-app-locales "$MAESTRO_APP_ID" --locales fr-FR
    else
        echo "⚠️ Version Android de l'émulateur (API ${API_LEVEL:-inconnue}) inférieure à 13."
        echo "   Impossible de changer automatiquement la langue de l'application."
        echo "   Veuillez changer manuellement la langue du système en français dans les paramètres Android."
        read -p "   Appuyez sur Entrée lorsque c'est fait... "
    fi
fi

echo "✅ Emulateur configuré !"

# 4. Lancement des tests Maestro
MAESTRO_ARGS=(
    -e MAESTRO_APP_ID="$MAESTRO_APP_ID"
    -e MAESTRO_APP_NAME="$MAESTRO_APP_NAME"
    -e MAESTRO_USERNAME="$MAESTRO_USERNAME"
    -e MAESTRO_PASSWORD="$MAESTRO_PASSWORD"
    -e MAESTRO_RECOVERY_KEY="$MAESTRO_RECOVERY_KEY"
    -e MAESTRO_ROOM_NAME="$MAESTRO_ROOM_NAME"
    -e MAESTRO_INVITEE1_MXID="$MAESTRO_INVITEE1_MXID"
    -e MAESTRO_INVITEE2_MXID="$MAESTRO_INVITEE2_MXID"
    -e MAESTRO_TOTP_SECRET="$MAESTRO_TOTP_SECRET"
    -e MAESTRO_SPACE_NAME="$MAESTRO_SPACE_NAME"
    -e MAESTRO_SPACE_DESCRIPTION="$MAESTRO_SPACE_DESCRIPTION"
)

if [ "$WITH_TEST_LOGIN_FROM_CLASSIC" -eq 1 ]; then
    MAESTRO_ARGS+=(-e MAESTRO_TEST_LOGIN_FROM_CLASSIC="true")
fi

EFFECTIVE_RUN_ID="${RUN_ID_ARG:-${MAESTRO_RUN_ID:-}}"
if [ -n "$EFFECTIVE_RUN_ID" ]; then
    echo "🏷️ Utilisation du runId fourni : $EFFECTIVE_RUN_ID"
    MAESTRO_ARGS+=(-e MAESTRO_RUN_ID="$EFFECTIVE_RUN_ID")
fi

if [ "$IS_RESUME" -eq 1 ]; then
    echo "🚀 Reprise de la suite de tests Maestro à partir de l'étape $START_STEP..."
    MAESTRO_ARGS+=(-e MAESTRO_START_STEP="$START_STEP")
else
    echo "🚀 Lancement de la suite de tests Maestro..."
fi

maestro test "${MAESTRO_ARGS[@]}" .maestro/allTests.yaml
