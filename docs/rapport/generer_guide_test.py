#!/usr/bin/env python3
"""
Génère docs/Guide_de_test_HEMA.pdf : guide pas à pas pour tester l'application à la main.

    python docs/rapport/generer_guide_test.py

Réutilise les polices, couleurs et composants de generer_rapport.py.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from reportlab.graphics.shapes import Drawing, Rect  # noqa: E402
from reportlab.lib import colors  # noqa: E402
from reportlab.lib.pagesizes import A4  # noqa: E402
from reportlab.lib.units import mm  # noqa: E402
from reportlab.platypus import (KeepTogether, PageBreak, Paragraph, SimpleDocTemplate, Spacer, Table,  # noqa: E402
                                TableStyle)

from generer_rapport import (FOND_ORANGE, FOND_VERT, GRIS, GRIS_CLAIR, MARINE, ORANGE, RACINE, ROUGE, S,  # noqa: E402
                             TRAIT, VERT, code, encadre, p, puces, tableau)

SORTIE = RACINE / "docs" / "Guide_de_test_HEMA.pdf"


def case():
    d = Drawing(9, 9)
    d.add(Rect(0.5, 0.5, 8, 8, fillColor=colors.white, strokeColor=GRIS, strokeWidth=0.8))
    return d


def tests(lignes):
    """Tableau de tests : n°, action, résultat attendu, case à cocher."""
    donnees = [[Paragraph("N°", S["entete"]), Paragraph("Action", S["entete"]),
                Paragraph("Résultat attendu", S["entete"]), Paragraph("OK", S["entete"])]]
    for n, action, attendu in lignes:
        donnees.append([Paragraph(f"<b>{n}</b>", S["cell"]), Paragraph(action, S["cell"]),
                        Paragraph(attendu, S["cell"]), case()])
    t = Table(donnees, colWidths=[11 * mm, 72 * mm, 79 * mm, 8 * mm], repeatRows=1)
    regles = [("VALIGN", (0, 0), (-1, -1), "TOP"), ("BACKGROUND", (0, 0), (-1, 0), MARINE),
              ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
              ("LEFTPADDING", (0, 0), (-1, -1), 4), ("RIGHTPADDING", (0, 0), (-1, -1), 4),
              ("LINEBELOW", (0, 0), (-1, -1), 0.4, TRAIT), ("ALIGN", (3, 1), (3, -1), "CENTER")]
    for i in range(2, len(donnees), 2):
        regles.append(("BACKGROUND", (0, i), (-1, i), GRIS_CLAIR))
    t.setStyle(TableStyle(regles))
    return t


def section(titre, intro, lignes, avant=None):
    bloc = [p(titre, "h1")]
    if intro:
        bloc.append(p(intro))
    if avant:
        bloc.extend(avant)
    bloc.append(tests(lignes))
    return bloc


def pied(c, doc):
    c.saveState()
    c.setStrokeColor(TRAIT)
    c.setLineWidth(0.5)
    c.line(20 * mm, 14 * mm, 190 * mm, 14 * mm)
    c.setFont("Texte", 7.6)
    c.setFillColor(GRIS)
    c.drawString(20 * mm, 9.5 * mm, "HÉMA — Guide de test de l’application")
    c.drawRightString(190 * mm, 9.5 * mm, f"{doc.page}")
    c.restoreState()


def entete_page1(c, doc):
    l, h = A4
    c.saveState()
    c.setFillColor(MARINE)
    c.rect(0, h - 40 * mm, l, 40 * mm, stroke=0, fill=1)
    c.setFillColor(ROUGE)
    c.rect(0, h - 41.5 * mm, l, 1.5 * mm, stroke=0, fill=1)
    c.setFillColor(colors.HexColor("#C9D6E5"))
    c.setFont("Texte-Demi", 9)
    c.drawString(20 * mm, h - 15 * mm, "HÉMA  ·  MINI-PROJET SOA 2026")
    c.setFillColor(colors.white)
    c.setFont("Texte-Gras", 22)
    c.drawString(20 * mm, h - 26 * mm, "Guide de test de l’application")
    c.setFont("Texte", 10)
    c.setFillColor(colors.HexColor("#D8E2EE"))
    c.drawString(20 * mm, h - 33 * mm, "Pas à pas, avec le résultat attendu de chaque action et une case à cocher.")
    c.restoreState()
    pied(c, doc)


def histoire():
    h = [Spacer(1, 30 * mm)]

    # ------------------------------------------------------------ 0. Préparation
    h.append(p("0. Avant de commencer", "h1"))
    h.append(p("Démarrer l’application", "h2"))
    h.append(tableau([
        ["Où", "Commande"],
        ["Racine du projet", code("docker compose up -d") + "  puis attendre ≈ 2 minutes"],
        ["Vérifier", code("docker compose ps") + "  : tous les services « Up » ou « healthy »"],
        ["Dossier frontend", code("npx pnpm@12.3.4 dev") + "  (laisser ce terminal ouvert)"],
    ], [38 * mm, 132 * mm]))
    h.append(p("Ouvrir ces onglets", "h2"))
    h.append(tableau([
        ["Onglet", "Adresse", "Sert à"],
        ["Application", "http://localhost:5173", "Tester comme un utilisateur"],
        ["MailDev", "http://localhost:1080", "Voir les e-mails envoyés (preuve que Kafka fonctionne)"],
        ["Eureka", "http://localhost:8761", "Voir les services enregistrés"],
        ["Zipkin", "http://localhost:9411", "Suivre une requête de service en service"],
    ], [30 * mm, 50 * mm, 90 * mm]))
    h.append(p("Comptes à utiliser", "h2"))
    h.append(tableau([
        ["Compte", "Mot de passe", "Particularité"],
        ["donneur@test.tn", "COMPTES_TEST_MDP du .env (Demo2026!)", "Donneur de démo, a déjà donné : inéligible 56 jours"],
        ["hopital@test.tn", "idem", "Hôpital"],
        ["banque-a@test.tn / banque-b@test.tn", "idem", "Banques A et B"],
        ["e2e.tn-00000011@test.tn", "MotDePasse-E2E-1", "Donneur, dernier don récent → refus « délai »"],
        ["e2e.tn-00000013@test.tn", "MotDePasse-E2E-1", "Donneur de 68 ans → refus « âge »"],
        ["e2e.tn-00000014@test.tn", "MotDePasse-E2E-1", "Contre-indication médicale → refus"],
        ["e2e.tn-00000015@test.tn", "MotDePasse-E2E-1", "45 kg au registre → refus « poids »"],
        ["e2e.tn-00000009@test.tn", "MotDePasse-E2E-1", "Donneur O− qui reçoit les « appels aux donneurs »"],
    ], [55 * mm, 52 * mm, 63 * mm]))
    h.append(Spacer(1, 6))
    h.append(encadre("Les comptes « e2e » n’existent pas ?",
                     "Ils sont créés par les tests automatiques. Lancez une fois "
                     + code("python e2e/scenarios_e2e.py --sans-pannes") + " depuis la racine du projet "
                     "(≈ 15 s), puis revenez à ce guide.", fond=FOND_ORANGE, bord=ORANGE))

    # ------------------------------------------------------------ 1. Connexion
    h.append(PageBreak())
    h.extend(section("1. Connexion et sécurité", "Vérifie Keycloak, la Gateway et les droits par rôle.", [
        ("1.1", "Sur http://localhost:5173, cliquer « Se connecter avec HÉMA », se connecter avec "
                "<i>hopital@test.tn</i>.", "Page de connexion Keycloak, puis retour sur l’espace hospitalier."),
        ("1.2", "Se déconnecter, se reconnecter avec <i>banque-a@test.tn</i>, puis avec <i>donneur@test.tn</i>.",
         "Chaque compte arrive sur son propre espace (banque, donneur)."),
        ("1.3", "Saisir un mauvais mot de passe sur la page Keycloak.", "Message d’erreur de Keycloak, pas d’accès."),
        ("1.4", "Connecté en donneur, taper l’adresse http://localhost:5173/hopital/dashboard.",
         "Accès refusé (page 403) : un donneur n’entre pas dans l’espace hôpital."),
        ("1.5", "Se déconnecter puis cliquer sur « Précédent » du navigateur.",
         "Retour à la connexion, aucune page protégée affichée."),
    ]))

    # ------------------------------------------------------------ 2. Inscription
    h.extend([Spacer(1, 8)] + section(
        "2. Inscription d’un donneur",
        "Vérifie l’appel SOAP <b>VerifierIdentite</b> au registre, la création du compte Keycloak et le mail "
        "Kafka. Cliquer « Créer un compte donneur ». Utiliser <b>TN-00000010</b> (prénom <b>Amira</b>, nom "
        "<b>Khelifi</b>, groupe <b>A+</b>) ; date de naissance d’un adulte, poids 55 kg. Faire les essais "
        "refusés <b>avant</b> l’essai correct : une identité ne s’inscrit qu’une fois.", [
            ("2.1", "Nom = <i>Trabelsi</i>, le reste correct.",
             "Refus : « …ne correspondent pas au registre national : <b>nom</b> »."),
            ("2.2", "Nom correct, prénom = <i>Sonia</i> et groupe = O−.", "Refus : « … : <b>prénom, groupe sanguin</b> »."),
            ("2.3", "Identifiant <i>TN-99999999</i>.", "Refus : « Identifiant inconnu du registre national »."),
            ("2.4", "Date de naissance d’une personne de 17 ans.", "Refus : « Le donneur doit être majeur »."),
            ("2.5", "Poids 45, ou mot de passe de 5 caractères, ou e-mail invalide.",
             "Message sous le champ concerné, rien n’est envoyé."),
            ("2.6", "Email <i>donneur@test.tn</i> (déjà utilisé).", "Refus : un compte existe déjà avec cet email."),
            ("2.7", "Tout correct : TN-00000010, Amira, KHELIFI (majuscules acceptées), A+.",
             "Compte créé, redirection vers la connexion Keycloak."),
            ("2.8", "Dans MailDev.", "Mail « Bienvenue sur Don de sang » reçu par l’adresse choisie."),
            ("2.9", "Se connecter avec le nouveau compte.", "Espace donneur avec le nom « Amira KHELIFI »."),
        ]))

    # ------------------------------------------------------------ 3. Donneur
    h.append(PageBreak())
    h.extend(section(
        "3. Espace donneur : proposer un don",
        "Vérifie Dons → Registre (SOAP) → Inventaire (gRPC) → Kafka.", [
            ("3.1", "Connecté avec le compte créé en 2.7, proposer un don à la <b>Banque A</b>.",
             "Statut <b>Acceptée</b> avec un numéro <i>REG-TN-00000010-AAAAMMJJ</i>."),
            ("3.2", "Dans MailDev.", "Mail « Mise à jour de votre don »."),
            ("3.3", "Reproposer un don.", "<b>Refusée</b> : « délai insuffisant… (minimum 56) »."),
            ("3.4", "Ouvrir l’historique, puis cliquer sur un don.",
             "Les dons s’affichent ; la page de détail montre « Don #… » avec banque, date et numéro."),
            ("3.5", "Activer puis désactiver « m’alerter par e-mail » dans le profil.",
             "La préférence est enregistrée (elle reste après rechargement)."),
            ("3.6", "Se connecter avec <i>e2e.tn-00000013@test.tn</i> et proposer un don.",
             "<b>Refusée</b> : « âge hors limites : 68 ans »."),
            ("3.7", "Même chose avec <i>e2e.tn-00000014@test.tn</i>.", "<b>Refusée</b> : contre-indication médicale."),
            ("3.8", "Même chose avec <i>e2e.tn-00000015@test.tn</i>.", "<b>Refusée</b> : poids insuffisant (45 kg)."),
            ("3.9", "Même chose avec <i>e2e.tn-00000011@test.tn</i>.", "<b>Refusée</b> : délai insuffisant."),
        ]))

    # ------------------------------------------------------------ 4. Hôpital
    h.extend([Spacer(1, 8)] + section(
        "4. Espace hôpital : demandes de poches",
        "Vérifie la réservation (gRPC ReserverPoches / LibererReservation) et la compatibilité ABO/Rh. "
        "Se connecter avec <i>hopital@test.tn</i>.", [
            ("4.1", "Vue d’ensemble.", "« Demandes totales » affiche un nombre (pas « — »)."),
            ("4.2", "Stocks : noter le stock A+, A−, O+ et O−.", "Valeurs affichées par groupe et par banque."),
            ("4.3", "Créer une demande <b>A+ × 2</b>, urgence Normale.",
             "<b>Acceptée</b> ; la répartition indique la ou les banques et des groupes compatibles (A+, A−, O+, O−)."),
            ("4.4", "Cliquer « Suivre la demande », ou la référence #DEM-… dans la liste.",
             "Page « Demande #… » avec le détail et la répartition (aucune erreur)."),
            ("4.5", "Annuler la demande (bouton puis confirmation).",
             "Statut <b>Annulée</b> ; le stock revient aux valeurs notées en 4.2."),
            ("4.6", "Créer une demande <b>O− × 15</b>, urgence Urgente.",
             "<b>En attente</b> (stock insuffisant), aucune poche réservée."),
            ("4.7", "Dans MailDev.",
             "Mail « Appel aux donneurs » pour <i>e2e.tn-00000009@test.tn</i> + mail à l’hôpital."),
            ("4.8", "Créer une demande avec une quantité de 0 ou de 21.", "Refusé par le formulaire."),
            ("4.9", "Liste des demandes : filtrer, rechercher, page suivante.",
             "Les filtres agissent ; la pagination indique « Page 1 sur N »."),
        ]))

    # ------------------------------------------------------------ 5. Banque
    h.append(PageBreak())
    h.extend(section(
        "5. Espace banque de sang",
        "Vérifie gRPC AjouterPoche et GetStock. Se connecter avec <i>banque-a@test.tn</i>.", [
            ("5.1", "Vue d’ensemble.",
             "Indicateurs, graphique, et liste « Groupes à surveiller » (moins de 5 poches) avec un bouton Ajouter."),
            ("5.2", "Gestion des stocks.",
             "Tableau des 8 groupes : poches, niveau, état (Critique / Faible / Suffisant), receveurs compatibles."),
            ("5.3", "Filtre « À surveiller uniquement », puis « Exporter ».",
             "Seuls les groupes sous 5 poches restent ; un fichier CSV est téléchargé."),
            ("5.4", "Sur la ligne A−, cliquer « + Ajouter une poche ».", "Le formulaire s’ouvre avec le groupe A− présélectionné."),
            ("5.5", "Regarder la date de péremption.",
             "Remplie automatiquement : date de collecte + 42 jours."),
            ("5.6", "Changer la date de collecte (ex. il y a 10 jours).", "La péremption se recalcule (collecte + 42 jours)."),
            ("5.7", "Valider avec 450 ml.", "« Poche enregistrée » ; le stock A− de la Banque A augmente de 1."),
            ("5.8", "Essayer un volume de 100 ml, puis de 700 ml.", "Message « 200 ml minimum » / « 600 ml maximum »."),
            ("5.9", "Se connecter avec <i>banque-b@test.tn</i>.", "Seul le stock de la Banque B est visible."),
        ]))

    # ------------------------------------------------------------ 6. Pannes
    h.extend([Spacer(1, 8)] + section(
        "6. Résilience : simuler des pannes",
        "Dans un terminal, à la racine du projet. Après chaque « start », attendre environ 1 minute.", [
            ("6.1", code("docker compose stop registre-service") + " puis un donneur propose un don.",
             "Don <b>En attente</b> : « Registre indisponible : vérification d’éligibilité différée »."),
            ("6.2", code("docker compose start registre-service"), "Après 1 minute, les dons sont à nouveau traités."),
            ("6.3", code("docker compose stop inventaire-service") + " puis l’hôpital crée une demande et ouvre les stocks.",
             "Demande <b>En attente</b> immédiatement ; message « Service Inventaire indisponible » sur la page "
             "des stocks."),
            ("6.4", code("docker compose start inventaire-service"), "Les stocks s’affichent de nouveau."),
            ("6.5", code("docker compose stop notification-service") + " puis l’hôpital crée une demande.",
             "La demande fonctionne, mais aucun mail n’arrive dans MailDev."),
            ("6.6", code("docker compose start notification-service"),
             "Le mail de 6.5 arrive : Kafka l’avait gardé."),
            ("6.7", code("docker compose stop kafka") + " puis créer une demande ; ensuite "
             + code("docker compose start kafka") + ".",
             "La demande fonctionne quand même ; les mails reprennent après le redémarrage."),
        ]))

    # ------------------------------------------------------------ 7. Observabilité + automatiques
    h.append(PageBreak())
    h.extend(section("7. Observer le système", None, [
        ("7.1", "Ouvrir Eureka (http://localhost:8761).",
         "5 services : DONS, GATEWAY, INVENTAIRE-SERVICE, REGISTRE-SERVICE, NOTIFICATION-SERVICE."),
        ("7.2", "Zipkin : « Run Query », puis ouvrir une trace de <i>dons</i> correspondant à un don.",
         "La trace passe par <i>registre-service</i> puis <i>inventaire-service</i>."),
        ("7.3", "Ouvrir http://localhost:8083/ws/registre.wsdl.", "WSDL avec 5 opérations, dont VerifierIdentite."),
        ("7.4", "Ouvrir http://localhost:8081/swagger-ui.html.", "Documentation de l’API REST de Dons."),
    ]))
    h.extend([Spacer(1, 8)] + section("8. Tests automatiques", "Depuis la racine du projet.", [
        ("8.1", code("python e2e/scenarios_e2e.py --sans-pannes"), "« Bilan : … réussis, 0 échoués » (≈ 15 s)."),
        ("8.2", code("python e2e/scenarios_e2e.py"), "Même chose avec les pannes réelles (≈ 1 min 30), 0 échoué."),
        ("8.3", code("cd services") + " puis " + code("mvn verify"), "BUILD SUCCESS (Docker doit tourner)."),
        ("8.4", code("cd frontend") + " puis " + code("npx pnpm@12.3.4 run build"), "« built in … » sans erreur."),
    ]))

    # ------------------------------------------------------------ Dépannage
    h.append(Spacer(1, 8))
    h.append(KeepTogether([
        p("9. En cas de problème", "h1"),
        tableau([
            ["Symptôme", "Solution"],
            ["Page blanche ou erreur 503 juste après le démarrage", "Attendre 1 à 2 minutes et recharger la page."],
            ["« Compte local introuvable » (403) ou inscription en 503",
             "Le realm Keycloak est ancien : voir la commande « Keycloak » du README, puis redémarrer Dons."],
            ["Plus d’identité libre pour s’inscrire, donneurs tous inéligibles",
             "Repartir de zéro : " + code("docker compose down -v") + " puis " + code("docker compose up -d")
             + " (attention : efface toutes les bases et les comptes créés), puis " + code("python e2e/scenarios_e2e.py --sans-pannes")
             + " pour recréer les comptes e2e."],
            ["Le front ne répond pas", "Relancer " + code("npx pnpm@12.3.4 dev") + " dans le dossier frontend."],
            ["Un résultat diffère de ce guide", "Noter le n° du test et le message affiché, puis signaler le problème."],
        ], [60 * mm, 110 * mm]),
    ]))
    return h


def main():
    doc = SimpleDocTemplate(str(SORTIE), pagesize=A4, leftMargin=20 * mm, rightMargin=20 * mm,
                            topMargin=18 * mm, bottomMargin=20 * mm, title="HÉMA — Guide de test",
                            author="Équipe HÉMA", subject="Guide de test manuel de l’application")
    doc.build(histoire(), onFirstPage=entete_page1, onLaterPages=pied)
    print(f"Guide généré : {SORTIE}")


if __name__ == "__main__":
    main()
