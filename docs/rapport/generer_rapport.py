#!/usr/bin/env python3
"""
Génère docs/Rapport_HEMA.pdf (rapport du mini-projet SOA).

    python -m pip install --user reportlab
    python docs/rapport/generer_rapport.py

Pour faire figurer l'équipe sur la page de garde, renseigner EQUIPE ci-dessous.
"""
from pathlib import Path

from reportlab.graphics.shapes import Drawing, Line, Polygon, Rect, String
from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import (KeepTogether, PageBreak, Paragraph, SimpleDocTemplate, Spacer, Table,
                                TableStyle)

EQUIPE = []          # ex. ["Prénom Nom — rôle", ...] ; vide = bloc non affiché
ENCADRANT = ""       # ex. "M. / Mme ..." ; vide = non affiché

RACINE = Path(__file__).resolve().parents[2]
SORTIE = RACINE / "docs" / "Rapport_HEMA.pdf"

# ------------------------------------------------------------------ polices et couleurs
POLICES = Path("C:/Windows/Fonts")
pdfmetrics.registerFont(TTFont("Texte", str(POLICES / "segoeui.ttf")))
pdfmetrics.registerFont(TTFont("Texte-Gras", str(POLICES / "segoeuib.ttf")))
pdfmetrics.registerFont(TTFont("Texte-Italique", str(POLICES / "segoeuii.ttf")))
pdfmetrics.registerFont(TTFont("Texte-Demi", str(POLICES / "seguisb.ttf")))
pdfmetrics.registerFont(TTFont("Code", str(POLICES / "consola.ttf")))
pdfmetrics.registerFontFamily("Texte", normal="Texte", bold="Texte-Gras", italic="Texte-Italique",
                              boldItalic="Texte-Gras")

ROUGE = colors.HexColor("#B3261E")
MARINE = colors.HexColor("#12355B")
ENCRE = colors.HexColor("#1F2A37")
GRIS = colors.HexColor("#5B6676")
GRIS_CLAIR = colors.HexColor("#EEF1F5")
TRAIT = colors.HexColor("#C9D1DB")
FOND_ROUGE = colors.HexColor("#FBEDEC")
FOND_BLEU = colors.HexColor("#EAF1F8")
FOND_VERT = colors.HexColor("#EAF5EE")
FOND_ORANGE = colors.HexColor("#FDF3E7")
VERT = colors.HexColor("#2E7D4F")
ORANGE = colors.HexColor("#B4651B")

# ------------------------------------------------------------------ styles
S = {
    "corps": ParagraphStyle("corps", fontName="Texte", fontSize=9.6, leading=14, textColor=ENCRE,
                            alignment=TA_JUSTIFY, spaceAfter=5),
    "puce": ParagraphStyle("puce", fontName="Texte", fontSize=9.6, leading=13.6, textColor=ENCRE,
                           leftIndent=12, bulletIndent=2, spaceAfter=2.5),
    "h1": ParagraphStyle("h1", fontName="Texte-Gras", fontSize=17, leading=21, textColor=MARINE,
                         spaceBefore=4, spaceAfter=8),
    "h2": ParagraphStyle("h2", fontName="Texte-Demi", fontSize=11.5, leading=15, textColor=ROUGE,
                         spaceBefore=9, spaceAfter=4),
    "cell": ParagraphStyle("cell", fontName="Texte", fontSize=8.4, leading=11.2, textColor=ENCRE),
    "cellg": ParagraphStyle("cellg", fontName="Texte-Gras", fontSize=8.4, leading=11.2, textColor=ENCRE),
    "entete": ParagraphStyle("entete", fontName="Texte-Demi", fontSize=8.4, leading=11, textColor=colors.white),
    "legende": ParagraphStyle("legende", fontName="Texte-Italique", fontSize=8.2, leading=11, textColor=GRIS,
                              alignment=TA_CENTER, spaceBefore=3, spaceAfter=8),
    "encadre": ParagraphStyle("encadre", fontName="Texte", fontSize=9.2, leading=13.4, textColor=ENCRE),
}


def p(texte, style="corps"):
    return Paragraph(texte, S[style])


def puces(elements):
    return [Paragraph(e, S["puce"], bulletText="•") for e in elements]


def code(t):
    return f'<font name="Code" size="8.6" color="#12355B">{t}</font>'


def tableau(lignes, largeurs, entete=True, zebre=True, premiere_gras=False):
    donnees = []
    for i, ligne in enumerate(lignes):
        cellules = []
        for j, c in enumerate(ligne):
            style = "entete" if (entete and i == 0) else ("cellg" if (premiere_gras and j == 0) else "cell")
            cellules.append(Paragraph(c, S[style]))
        donnees.append(cellules)
    t = Table(donnees, colWidths=largeurs, repeatRows=1 if entete else 0)
    regles = [("VALIGN", (0, 0), (-1, -1), "TOP"),
              ("TOPPADDING", (0, 0), (-1, -1), 4), ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
              ("LEFTPADDING", (0, 0), (-1, -1), 5), ("RIGHTPADDING", (0, 0), (-1, -1), 5),
              ("LINEBELOW", (0, 0), (-1, -1), 0.4, TRAIT)]
    if entete:
        regles.append(("BACKGROUND", (0, 0), (-1, 0), MARINE))
    if zebre:
        for i in range(1 if entete else 0, len(lignes)):
            if i % 2 == 0:
                regles.append(("BACKGROUND", (0, i), (-1, i), GRIS_CLAIR))
    t.setStyle(TableStyle(regles))
    return t


def encadre(titre, texte, fond=FOND_BLEU, bord=MARINE):
    contenu = Paragraph(f'<font name="Texte-Gras" color="{bord.hexval()}">{titre}</font><br/>{texte}', S["encadre"])
    t = Table([[contenu]], colWidths=[170 * mm])
    t.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, -1), fond), ("LINEBEFORE", (0, 0), (0, -1), 2.5, bord),
                           ("LEFTPADDING", (0, 0), (-1, -1), 9), ("RIGHTPADDING", (0, 0), (-1, -1), 9),
                           ("TOPPADDING", (0, 0), (-1, -1), 7), ("BOTTOMPADDING", (0, 0), (-1, -1), 7)]))
    return t


# ------------------------------------------------------------------ schémas
def boite(d, x, y, l, h, titre, sous_titre="", fond=colors.white, bord=MARINE, couleur_titre=MARINE):
    d.add(Rect(x, y, l, h, rx=5, ry=5, fillColor=fond, strokeColor=bord, strokeWidth=0.9))
    if sous_titre:
        d.add(String(x + l / 2, y + h / 2 + 2, titre, fontName="Texte-Gras", fontSize=8.2,
                     fillColor=couleur_titre, textAnchor="middle"))
        d.add(String(x + l / 2, y + h / 2 - 8.5, sous_titre, fontName="Texte", fontSize=6.8, fillColor=GRIS,
                     textAnchor="middle"))
    else:
        d.add(String(x + l / 2, y + h / 2 - 3, titre, fontName="Texte-Gras", fontSize=8.2, fillColor=couleur_titre,
                     textAnchor="middle"))


def fleche(d, x1, y1, x2, y2, couleur=ENCRE, largeur=1.0, tirets=None, etiquette="", dx=0, dy=0, ancre="middle"):
    d.add(Line(x1, y1, x2, y2, strokeColor=couleur, strokeWidth=largeur, strokeDashArray=tirets))
    import math
    a = math.atan2(y2 - y1, x2 - x1)
    t = 6
    d.add(Polygon([x2, y2, x2 - t * math.cos(a - 0.42), y2 - t * math.sin(a - 0.42),
                   x2 - t * math.cos(a + 0.42), y2 - t * math.sin(a + 0.42)],
                  fillColor=couleur, strokeColor=couleur, strokeWidth=0.5))
    if etiquette:
        d.add(String((x1 + x2) / 2 + dx, (y1 + y2) / 2 + dy, etiquette, fontName="Texte-Demi", fontSize=6.8,
                     fillColor=couleur, textAnchor=ancre))


def schema_architecture():
    d = Drawing(482, 372)
    # Client et sécurité
    boite(d, 120, 330, 170, 34, "Navigateur — React 19 / Vite", ":5173 (proxy /api → Gateway)", fond=FOND_BLEU)
    boite(d, 352, 330, 126, 34, "Keycloak 25", ":8090 — realm hema", fond=FOND_ORANGE, bord=ORANGE,
          couleur_titre=ORANGE)
    fleche(d, 290, 351, 351, 351, couleur=ORANGE, etiquette="OIDC + PKCE", dy=4)
    # Gateway
    boite(d, 120, 262, 170, 34, "API Gateway", "Spring Cloud Gateway — :8082", fond=FOND_BLEU)
    fleche(d, 205, 330, 205, 297, etiquette="REST/JSON + Bearer JWT", dx=5, ancre="start")
    # Dons
    boite(d, 105, 180, 200, 44, "Service Dons — orchestrateur", "REST :8081 · Resilience4j · dons_db",
          fond=FOND_ROUGE, bord=ROUGE, couleur_titre=ROUGE)
    fleche(d, 205, 262, 205, 225, etiquette="lb://dons (Eureka)", dx=5, ancre="start")
    fleche(d, 305, 214, 400, 329, couleur=ORANGE, tirets=[3, 2], etiquette="JWKS + API Admin", dx=30, dy=-4)
    # Services métier
    boite(d, 4, 70, 128, 40, "Registre national", "SOAP :8083 · registre_db", fond=FOND_VERT, bord=VERT,
          couleur_titre=VERT)
    boite(d, 150, 70, 128, 40, "Inventaire", "gRPC :9090 · inventaire_db", fond=FOND_VERT, bord=VERT,
          couleur_titre=VERT)
    boite(d, 296, 70, 84, 40, "Kafka", "notifications.email", fond=GRIS_CLAIR, bord=GRIS, couleur_titre=ENCRE)
    boite(d, 396, 70, 82, 40, "Notification", ":8084 · notif_db", fond=FOND_VERT, bord=VERT, couleur_titre=VERT)
    boite(d, 396, 8, 82, 30, "MailDev", ":1080 (SMTP 1025)", fond=GRIS_CLAIR, bord=GRIS, couleur_titre=ENCRE)
    fleche(d, 150, 180, 75, 111, couleur=VERT, largeur=1.2, etiquette="SOAP/XML (WSDL)", dx=-28, dy=4)
    fleche(d, 210, 180, 214, 111, couleur=VERT, largeur=1.2, etiquette="gRPC/Protobuf", dx=6, ancre="start")
    fleche(d, 262, 180, 330, 111, couleur=GRIS, largeur=1.2, etiquette="événements", dx=22, dy=6)
    fleche(d, 262, 70, 302, 76, couleur=GRIS, largeur=1.0, tirets=[3, 2], etiquette="STOCK_CRITIQUE", dx=-14,
           dy=-16)
    fleche(d, 380, 90, 395, 90, couleur=GRIS, largeur=1.2)
    fleche(d, 437, 70, 437, 39, couleur=GRIS, etiquette="SMTP", dx=4, ancre="start")
    # Infrastructure transverse
    # Infrastructure transverse : colonne libre à gauche (utilisée par tous les services)
    d.add(Rect(4, 160, 96, 104, rx=5, ry=5, fillColor=colors.white, strokeColor=TRAIT, strokeWidth=0.8,
               strokeDashArray=[3, 2]))
    d.add(String(52, 252, "Infrastructure", fontName="Texte-Gras", fontSize=7.4, fillColor=GRIS,
                 textAnchor="middle"))
    for i, (t, s) in enumerate([("Config Server", ":8888 · configuration"), ("Eureka", ":8761 · découverte"),
                                ("Zipkin", ":9411 · traces")]):
        y = 232 - i * 25
        d.add(String(14, y, t, fontName="Texte-Demi", fontSize=7.6, fillColor=MARINE))
        d.add(String(14, y - 9, s, fontName="Texte", fontSize=6.8, fillColor=GRIS))
    return d


def schema_sequence_don():
    d = Drawing(482, 268)
    acteurs = [("Navigateur", 30), ("Gateway", 105), ("Dons", 190), ("Registre (SOAP)", 280),
               ("Inventaire (gRPC)", 370), ("Kafka → Notif.", 452)]
    for nom, x in acteurs:
        d.add(Rect(x - 36, 244, 72, 20, rx=4, ry=4, fillColor=FOND_BLEU, strokeColor=MARINE, strokeWidth=0.7))
        d.add(String(x, 251, nom, fontName="Texte-Gras", fontSize=7, fillColor=MARINE, textAnchor="middle"))
        d.add(Line(x, 244, x, 6, strokeColor=TRAIT, strokeWidth=0.8, strokeDashArray=[2, 2]))
    X = dict((n.split(" ")[0], x) for n, x in acteurs)
    etapes = [
        ("Navigateur", "Gateway", "POST /api/v1/dons {codeBanque}", ENCRE, False),
        ("Gateway", "Dons", "relais + Authorization: Bearer", ENCRE, False),
        ("Dons", "Dons", "contrôles locaux : donneur, banque, majorité", GRIS, False),
        ("Dons", "Registre", "VerifierEligibilite", VERT, False),
        ("Registre", "Dons", "eligible / motif", VERT, True),
        ("Dons", "Registre", "EnregistrerDon", VERT, False),
        ("Registre", "Dons", "numeroEnregistrement", VERT, True),
        ("Dons", "Inventaire", "AjouterPoche (deadline 2 s)", VERT, False),
        ("Inventaire", "Dons", "pocheId", VERT, True),
        ("Dons", "Kafka", "DON_STATUT_CHANGE (après commit)", GRIS, False),
        ("Dons", "Navigateur", "201 ACCEPTEE / REFUSEE · 202 EN_ATTENTE", ENCRE, True),
    ]
    def libelle(x, y_, texte, police, coul, ancre):
        # Fond blanc : le libellé reste lisible par-dessus les lignes de vie pointillées
        larg = pdfmetrics.stringWidth(texte, police, 6.8)
        x0 = x - larg / 2 if ancre == "middle" else x
        d.add(Rect(x0 - 2, y_ - 2, larg + 4, 9, fillColor=colors.white, strokeColor=None, strokeWidth=0))
        d.add(String(x, y_, texte, fontName=police, fontSize=6.8, fillColor=coul, textAnchor=ancre))

    y = 228
    for de, vers, texte, coul, retour in etapes:
        x1, x2 = X[de], X[vers]
        if x1 == x2:
            libelle(x1 + 6, y - 3, texte, "Texte-Italique", coul, "start")
        else:
            fleche(d, x1, y, x2 + (-1 if x2 > x1 else 1), y, couleur=coul, largeur=0.9,
                   tirets=[3, 2] if retour else None)
            libelle((x1 + x2) / 2, y + 3, texte, "Texte-Demi" if not retour else "Texte", coul, "middle")
        y -= 21
    return d


# ------------------------------------------------------------------ mise en page
def pied_de_page(c, doc):
    if doc.page == 1:
        return
    c.saveState()
    c.setStrokeColor(TRAIT)
    c.setLineWidth(0.5)
    c.line(20 * mm, 14 * mm, 190 * mm, 14 * mm)
    c.setFont("Texte", 7.6)
    c.setFillColor(GRIS)
    c.drawString(20 * mm, 9.5 * mm, "HÉMA — Rapport du mini-projet SOA 2026")
    c.drawRightString(190 * mm, 9.5 * mm, f"{doc.page}")
    c.restoreState()


def page_de_garde(c, doc):
    l, h = A4
    c.saveState()
    c.setFillColor(MARINE)
    c.rect(0, h - 118 * mm, l, 118 * mm, stroke=0, fill=1)
    c.setFillColor(ROUGE)
    c.rect(0, h - 121 * mm, l, 3 * mm, stroke=0, fill=1)
    c.setFillColor(colors.HexColor("#C9D6E5"))
    c.setFont("Texte-Demi", 10)
    c.drawString(22 * mm, h - 34 * mm, "MINI-PROJET SOA 2026  ·  RAPPORT TECHNIQUE")
    c.setFillColor(colors.white)
    c.setFont("Texte-Gras", 40)
    c.drawString(22 * mm, h - 58 * mm, "HÉMA")
    c.setFont("Texte", 17)
    c.drawString(22 * mm, h - 70 * mm, "Plateforme de coordination du don de sang")
    c.setFont("Texte", 10.5)
    c.setFillColor(colors.HexColor("#D8E2EE"))
    c.drawString(22 * mm, h - 84 * mm, "Donneurs, hôpitaux et banques de sang reliés par une architecture")
    c.drawString(22 * mm, h - 90 * mm, "orientée services : REST, SOAP, gRPC, Kafka et OAuth 2.0 / OpenID Connect.")
    c.restoreState()


def histoire():
    h = []
    h.append(Spacer(1, 128 * mm))
    infos = [["Sujet", "Plateforme de dons de sang : donneur, hôpital, banque de sang, registre national hérité"],
             ["Contenu", "Problème traité, architecture et rôle de chaque service, justification des protocoles, "
                         "tests, difficultés rencontrées, limites et pistes d’amélioration"],
             ["Dépôt", "Projet_SOA — services Spring Boot (<i>services/</i>), front React (<i>frontend/</i>), "
                       "infrastructure (<i>docker-compose.yml</i>, <i>infra/</i>)"]]
    if EQUIPE:
        infos.append(["Équipe", "<br/>".join(EQUIPE)])
    if ENCADRANT:
        infos.append(["Encadrant", ENCADRANT])
    t = tableau(infos, [32 * mm, 138 * mm], entete=False, zebre=False, premiere_gras=True)
    h.append(t)
    h.append(Spacer(1, 10 * mm))
    h.append(encadre("En une phrase",
                     "Un service <b>Dons</b> expose une API REST au front ; il orchestre un <b>registre national "
                     "SOAP</b> (système hérité) et un <b>inventaire gRPC</b> multi-banques, publie des événements "
                     "<b>Kafka</b> transformés en e-mails, le tout derrière une <b>API Gateway</b> et sécurisé par "
                     "<b>Keycloak</b>. Les quatre services métier ont chacun leur base PostgreSQL."))
    h.append(PageBreak())

    # 1 ---------------------------------------------------------------
    h.append(p("1. Problème traité", "h1"))
    h.append(p("Le don de sang met en jeu trois acteurs qui, sans outil commun, se coordonnent par téléphone "
               "ou par tableur : le <b>donneur</b>, qui ne sait pas s’il est éligible ni où donner ; "
               "l’<b>hôpital</b>, qui doit trouver en urgence des poches compatibles avec un patient ; la "
               "<b>banque de sang</b>, qui gère un stock périssable (42 jours pour une poche de sang total). "
               "À cela s’ajoute un <b>registre national des donneurs</b>, système existant qu’on ne peut pas "
               "réécrire et qui fait foi sur l’identité et l’éligibilité."))
    h.append(p("Besoins couverts", "h2"))
    h.append(tableau([
        ["Acteur", "Ce que la plateforme lui permet"],
        ["Donneur", "S’inscrire (identité vérifiée auprès du registre), proposer un don dans une banque, suivre "
                    "l’historique et le motif d’un refus, recevoir des alertes quand son groupe manque."],
        ["Hôpital", "Créer une demande (groupe, quantité, urgence) servie automatiquement en poches "
                    "<i>compatibles</i> réparties sur plusieurs banques, suivre et annuler ses demandes, "
                    "consulter le stock du réseau."],
        ["Banque de sang", "Enregistrer les poches collectées, consulter son stock par groupe ; les poches "
                           "périmées sont exclues automatiquement et un stock critique déclenche une alerte."],
        ["Registre national", "Reste la référence (identité, âge, poids, délai de 56 jours entre deux dons, "
                              "contre-indications) et enregistre officiellement chaque don."],
    ], [32 * mm, 138 * mm], premiere_gras=True))
    h.append(p("Règles métier implémentées", "h2"))
    h.extend(puces([
        "<b>Compatibilité ABO/Rh</b> : un receveur O− ne reçoit que du O− ; AB+ reçoit tous les groupes. "
        "Dons calcule la liste des groupes compatibles, l’Inventaire réserve sans connaître la règle.",
        "<b>Éligibilité</b> (registre) : 18–65 ans, au moins 50 kg, 56 jours depuis le dernier don, "
        "pas de contre-indication ; le motif exact du refus est renvoyé au donneur.",
        "<b>Identité à l’inscription</b> : nom, prénom et groupe sanguin saisis doivent correspondre au registre "
        "(sans tenir compte de la casse, des accents ni des tirets).",
        "<b>Stock</b> : une poche est périmée dès sa date de péremption ; réservation « tout ou rien » "
        "(stock insuffisant → demande EN_ATTENTE, rien n’est réservé) ; alerte sous 3 poches par banque et groupe.",
    ]))

    # 2 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("2. Architecture", "h1"))
    h.append(p("Nous avons retenu une architecture orientée services : chaque responsabilité métier est un "
               "service Spring Boot (Java 21, Spring Boot 3.3.5, Spring Cloud 2023.0.3) qui possède ses propres "
               "données. Le front ne parle qu’à la Gateway ; seul le service Dons connaît les autres services."))
    h.append(schema_architecture())
    h.append(p("Figure 1 — Architecture déployée par docker-compose.yml (ports exposés sur la machine hôte)",
               "legende"))
    h.append(p("Principes structurants", "h2"))
    h.extend(puces([
        "<b>Une base par service</b> (dons_db, registre_db, inventaire_db, notification_db) : Dons ne lit jamais "
        "la base d’Inventaire, il garde seulement une trace locale de la répartition (<i>Allocation</i>) et un code "
        "de banque (<i>BANQUE-A</i>), pas une clé étrangère.",
        "<b>Contrats partagés et versionnés</b> : " + code("inventaire/v1/inventaire.proto") + " et "
        + code("registre.xsd") + " sont des modules Maven (<i>services/contrats</i>) dont dépendent à la fois le "
        "client et le serveur ; une incompatibilité casse la compilation, pas la production.",
        "<b>Orchestration plutôt que chorégraphie</b> pour les parcours synchrones (Dons pilote Registre puis "
        "Inventaire), <b>événements</b> pour ce qui peut être différé (e-mails).",
        "<b>Configuration externalisée</b> (Config Server) et <b>découverte</b> (Eureka) : aucune adresse de "
        "service n’est écrite en dur ; tous les secrets viennent de variables d’environnement (.env).",
    ]))

    # 3 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("3. Rôle de chaque service", "h1"))
    h.append(tableau([
        ["Service", "Port(s)", "Responsabilité et contenu"],
        ["Front React", "5173", "Espaces Donneur / Hôpital / Banque (React 19, TanStack Query, Zod). Connexion "
                                "OIDC Authorization Code + PKCE (oidc-client-ts) ; le mot de passe n’est saisi que "
                                "sur la page Keycloak. Tous les appels passent par <i>services/api.ts</i>."],
        ["API Gateway", "8082", "Point d’entrée unique : route <i>/api/**</i> vers <i>lb://dons</i> (résolu par "
                                "Eureka), relaie le jeton tel quel, CORS pour le front."],
        ["Dons", "8081", "Cœur métier et orchestrateur : API REST /api/v1 (OpenAPI/Swagger), comptes locaux, dons, "
                         "demandes, compatibilité ABO/Rh. Client SOAP (WebServiceTemplate) et gRPC, circuit "
                         "breakers Resilience4j, producteur Kafka, Resource Server OAuth2 (validation RS256 par "
                         "JWKS) et client de l’API Admin Keycloak pour créer les comptes."],
        ["Registre", "8083 /ws", "Simulation du registre national hérité, en Spring-WS <i>contract-first</i> : "
                                 "WSDL généré depuis le XSD, 5 opérations (VerifierExistence, VerifierIdentite, "
                                 "VerifierEligibilite, EnregistrerDon, ListerDonneursEligibles), SOAP Faults typés "
                                 "avec détail <i>ErreurRegistre</i>. 15 donneurs fictifs."],
        ["Inventaire", "9090 gRPC<br/>8095 HTTP", "Stock des poches de 3 banques : 6 RPC (GetStock, ReserverPoches, "
                                                  "LibererReservation, ConfirmerSortie, AjouterPoche, StreamStocks en "
                                                  "streaming serveur). Algorithme de répartition multi-banques, "
                                                  "verrou optimiste, tâche planifiée de péremption (minuit), "
                                                  "détection du seuil critique publiée sur Kafka."],
        ["Notification", "8084", "Consommateur Kafka : transforme chaque événement en e-mail (SMTP → MailDev), "
                                 "historique des envois (statut, tentatives) en base, pas de double envoi d’un même "
                                 "message Kafka (clé unique topic/partition/offset), "
                                 "API d’historique protégée (HTTP Basic), purge à 30 jours."],
        ["Keycloak", "8090", "Fournisseur d’identité : realm <i>hema</i> importé au démarrage, rôles DONNEUR / "
                             "HOPITAL / BANQUE, client public <i>hema-frontend</i> (PKCE), client confidentiel "
                             "<i>hema-backend</i> (gestion des comptes)."],
        ["Config Server", "8888", "Configuration centralisée (profil native) de tous les services."],
        ["Eureka", "8761", "Annuaire : chaque service s’enregistre, la Gateway y trouve Dons."],
        ["Kafka + Zookeeper", "9092", "Bus d’événements, topic <i>notifications.email</i>."],
        ["Zipkin", "9411", "Traces distribuées (Micrometer/Brave), propagées sur HTTP, SOAP, gRPC et Kafka."],
        ["PostgreSQL ×4", "5434–5437", "Une base par service métier (+ pgAdmin sur 5050)."],
    ], [27 * mm, 20 * mm, 123 * mm], premiere_gras=True))
    h.append(p("Données de référence partagées entre services", "h2"))
    h.append(p("Les services ne partagent aucune base, mais quelques identifiants doivent rester identiques de "
               "part et d’autre d’une frontière. Ce sont eux qui ont causé les erreurs les plus difficiles à "
               "diagnostiquer (section 8) ; ils sont donc fixés et testés explicitement."))
    h.append(tableau([
        ["Identifiant", "Défini dans", "Utilisé par", "Garde-fou"],
        ["Identifiant national (TN-00000001…)", "Registre (data.sql)", "Dons (donneur local)",
         "Vérifié par SOAP à l’inscription et à chaque don"],
        ["Code de banque (BANQUE-A, -B, -C)", "Inventaire (data.sql)", "Dons (comptes banque, allocations)",
         "NOT_FOUND gRPC → 404 si inconnu"],
        ["Identifiant Keycloak (sub) des comptes de démo", "realm-hema.json", "Dons (lien compte local)",
         "Test : identifiants identiques au realm ; relien au démarrage"],
        ["Rôles DONNEUR / HOPITAL / BANQUE", "realm-hema.json", "Dons (règles d’accès)",
         "Seuls ces trois rôles sont retenus du jeton"],
        ["Topic notifications.email et format JSON", "Configuration (Config Server)", "Dons, Inventaire, Notification",
         "Même record d’événement dans les trois services"],
    ], [44 * mm, 36 * mm, 42 * mm, 48 * mm], premiere_gras=True))

    # 4 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("4. Choix des protocoles et justification", "h1"))
    h.append(p("Le sujet impose de faire cohabiter plusieurs styles d’intégration. Plutôt que d’utiliser chaque "
               "protocole « pour le principe », nous l’avons placé là où ses propriétés répondent à une contrainte "
               "réelle du métier."))
    h.append(tableau([
        ["Protocole", "Où", "Pourquoi ce choix"],
        ["REST / JSON", "Front → Gateway → Dons",
         "Consommé par un navigateur : HTTP, JSON et codes de statut sont natifs. Ressources claires "
         "(/dons, /demandes, /stocks, /poches), erreurs au format ProblemDetail (RFC 7807), documentation OpenAPI."],
        ["SOAP / XML", "Dons → Registre",
         "Le registre est un système <b>hérité</b> d’administration publique : on s’y adapte, on ne le réécrit pas. "
         "Contrat formel (WSDL/XSD) validé des deux côtés, erreurs métier typées (SOAP Faults), "
         "classes générées par JAXB. C’est le cas d’usage historique de SOAP."],
        ["gRPC / Protobuf", "Dons → Inventaire",
         "Échanges internes, fréquents et typés (réserver, libérer, ajouter) : contrat .proto versionné (v1), "
         "binaire compact sur HTTP/2, <b>deadlines</b> natives (2 s), codes de statut riches (RESOURCE_EXHAUSTED = "
         "stock insuffisant, NOT_FOUND = banque inconnue) et <b>streaming serveur</b> pour le stock temps réel."],
        ["Kafka", "Dons, Inventaire → Notification",
         "Les e-mails ne doivent ni ralentir ni faire échouer une demande : publication <b>asynchrone</b>, après "
         "commit, découplage temporel (un message attend si Notification est arrêté) et ajout facile d’autres "
         "consommateurs."],
        ["OAuth 2.0 / OIDC (JWT)", "Front ↔ Keycloak, Dons",
         "Standard d’authentification déléguée : le front n’a jamais le mot de passe, Dons valide localement la "
         "signature RS256 via JWKS (sans appel par requête) et lit les rôles dans <i>realm_access</i>."],
    ], [27 * mm, 33 * mm, 110 * mm], premiere_gras=True))
    h.append(Spacer(1, 6))
    h.append(p("Pourquoi pas un seul protocole ?", "h2"))
    h.append(p("Tout faire en REST aurait été possible, mais aurait masqué les vraies contraintes : le registre "
               "impose son contrat XML, l’inventaire gagne à avoir des appels typés avec délai maximal garanti, et "
               "les notifications n’ont aucune raison d’être synchrones. Le prix de cette diversité est une "
               "complexité d’outillage (génération JAXB et protoc, trois styles d’erreurs) que nous avons contenue "
               "en traduisant chaque erreur distante en exception du domaine dans Dons "
               "(<i>RegistreClient</i>, <i>InventaireClient</i>) : le reste du code ne voit qu’un seul modèle d’erreur."))
    h.append(encadre("Traduction des erreurs distantes en HTTP",
                     "SOAP Fault <i>Client</i> « Donneur inconnu… » → 404 ; autre Fault <i>Client</i> → 409 ; "
                     "Fault <i>Server</i>, délai dépassé → panne (circuit breaker). gRPC RESOURCE_EXHAUSTED → "
                     "demande EN_ATTENTE ; NOT_FOUND → 404 ; INVALID_ARGUMENT → 400 ; UNAVAILABLE / "
                     "DEADLINE_EXCEEDED → 503 ou mode dégradé. Les erreurs métier n’ouvrent jamais le circuit."))

    # 5 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("5. Les parcours métier de bout en bout", "h1"))
    h.append(p("Proposer un don", "h2"))
    h.append(schema_sequence_don())
    h.append(p("Figure 2 — Séquence « proposer un don » (flèches pleines : appels ; pointillés : réponses)", "legende"))
    h.append(p("Si le registre refuse, le don est REFUSÉ avec le motif exact du registre. S’il est injoignable, "
               "le don passe EN_ATTENTE (HTTP 202) au lieu d’échouer. Si seul l’Inventaire est en panne, le don "
               "officiellement enregistré reste ACCEPTÉ avec le motif « poche à saisir par la banque »."))
    h.append(p("Créer une demande (hôpital)", "h2"))
    h.extend(puces([
        "Dons enregistre la demande, calcule les groupes compatibles (groupe exact en premier) et appelle "
        "<b>ReserverPoches</b> avec une référence opaque <i>DEM-id</i> : l’Inventaire ne connaît ni l’hôpital "
        "ni les règles ABO/Rh.",
        "L’Inventaire répartit sur une ou plusieurs banques, en excluant poches périmées et déjà réservées ; "
        "la répartition est renvoyée puis gardée par Dons (<i>Allocation</i>) → statut ACCEPTÉE.",
        "Stock insuffisant (RESOURCE_EXHAUSTED) : rien n’est réservé, la demande est EN_ATTENTE et Dons "
        "interroge le registre (<b>ListerDonneursEligibles</b>) pour solliciter par e-mail les donneurs compatibles "
        "qui ont accepté les alertes.",
        "Annulation : <b>LibererReservation</b> remet les poches en stock ; une seconde annulation renvoie 409.",
    ]))
    h.append(p("Inscrire un donneur", "h2"))
    h.append(p("Contrôles locaux (doublons, majorité), puis <b>VerifierIdentite</b> (SOAP) : le registre compare "
               "nom, prénom et groupe et ne renvoie qu’un indicateur de concordance par champ, jamais ses données — "
               "on ne peut donc pas lire le registre en essayant des identifiants. Le compte est ensuite créé dans "
               "Keycloak (API Admin, rôle DONNEUR), puis en base ; tout échec après la création Keycloak déclenche "
               "une <b>compensation</b> (suppression du compte) pour ne pas laisser d’orphelin."))

    # 6 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("6. Sécurité, résilience et observabilité", "h1"))
    h.append(p("Sécurité", "h2"))
    h.extend(puces([
        "Connexion OIDC Authorization Code + PKCE ; jeton renouvelé automatiquement, session expirée → retour à "
        "la connexion.",
        "Dons est <b>Resource Server</b> : signature RS256 (JWKS), émetteur, expiration et présence du <i>sub</i> "
        "vérifiés ; seuls les rôles métier connus sont retenus. 401 sans jeton ou jeton falsifié, 403 mauvais rôle.",
        "Cloisonnement des données : un donneur ne voit que ses dons, un hôpital ses demandes (404 sinon, pour ne "
        "pas révéler l’existence d’une ressource), une banque son propre stock (403 sur une autre banque).",
        "Aucun secret dans le dépôt : <i>.env</i> ignoré par Git, <i>.env.example</i> documenté ; mots de passe "
        "BCrypt en base locale, en clair uniquement en transit vers Keycloak.",
    ]))
    h.append(p("Résilience", "h2"))
    h.append(tableau([
        ["Panne", "Comportement observé (test réel : conteneur arrêté)"],
        ["Registre", "Inscription acceptée sans vérification (mode dégradé assumé) ; don → EN_ATTENTE (202)."],
        ["Inventaire", "Demande → EN_ATTENTE en 0,1 s (deadline 2 s, circuit breaker) ; stock → 503 ; reprise "
                       "immédiate au redémarrage."],
        ["Notification", "Les événements attendent dans Kafka ; les e-mails partent au redémarrage."],
        ["Kafka", "Les opérations métier réussissent quand même (publication « best effort », attente bornée "
                  "à 2 s au lieu de 60 s) ; les e-mails reprennent ensuite."],
    ], [27 * mm, 143 * mm], premiere_gras=True))
    h.append(p("Les circuit breakers (fenêtre de 10 appels, seuil 50 %, ouverture 15 s) ignorent les erreurs "
               "métier : un « stock insuffisant » n’est pas une panne. Les e-mails sont publiés <b>après le commit</b> "
               "de la transaction, pour ne jamais annoncer une opération annulée."))
    h.append(p("Observabilité", "h2"))
    h.append(p("Chaque service expose <i>/actuator/health</i> (utilisé par les healthchecks Docker). Les traces "
               "Zipkin suivent une requête du navigateur jusqu’au mail : une trace de don traverse Dons, le registre "
               "(SOAP, intercepteur dédié) et l’Inventaire (gRPC). L’historique des notifications permet de vérifier "
               "qu’un e-mail est bien parti (statut SENT, nombre de tentatives)."))

    # 7 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("7. Tests et validation", "h1"))
    h.append(tableau([
        ["Niveau", "Contenu", "Résultat"],
        ["Unitaires (JUnit 5, Mockito)", "Compatibilité ABO/Rh, éligibilité, péremption (veille/jour/lendemain), "
                                         "répartition multi-banques, normalisation des noms, traduction des erreurs, "
                                         "inscription et compensation Keycloak.", "0 échec"],
        ["Intégration Dons (MockMvc, H2)", "45 tests d’API : codes HTTP, sécurité par rôle, ProblemDetail, "
                                           "parcours don / demande / annulation.", "45 / 45"],
        ["Intégration Registre et Inventaire", "Testcontainers (vrai PostgreSQL + vrai data.sql) : endpoints SOAP "
                                               "réels, Faults et détail, serveur gRPC.", "0 échec"],
        ["Bout en bout (e2e/scenarios_e2e.py)", "89 scénarios contre la stack Docker réelle : Keycloak, Gateway, "
                                                "SOAP, gRPC, Kafka, mails, pannes réelles de 4 conteneurs, Eureka, "
                                                "Zipkin. Rejouable, sans mock.", "88 réussis, 0 échec"],
    ], [42 * mm, 98 * mm, 30 * mm], premiere_gras=True))
    h.append(Spacer(1, 4))
    h.append(p("Le script de bout en bout ne code pas les résultats attendus en dur pour l’éligibilité : il "
               "interroge d’abord le registre en SOAP, puis vérifie que Dons rend exactement la même décision et le "
               "même motif. Il reste ainsi juste quand les données de démonstration vieillissent. Le seul scénario "
               "non automatisé est l’observation du circuit breaker ouvert (endpoint protégé)."))
    h.append(p("Commandes", "h2"))
    h.append(tableau([
        ["Commande", "Effet"],
        [code("cd services &amp;&amp; mvn verify"), "Tests unitaires et d’intégration de tous les modules (Docker requis "
                                                    "pour Testcontainers)."],
        [code("python e2e/scenarios_e2e.py"), "Scénarios de bout en bout, pannes comprises (≈ 1 min 30)."],
        [code("python e2e/scenarios_e2e.py --sans-pannes"), "Même chose sans arrêter de conteneurs (≈ 15 s)."],
    ], [70 * mm, 100 * mm]))

    # 8 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("8. Difficultés rencontrées", "h1"))
    h.append(tableau([
        ["Difficulté", "Cause", "Solution retenue"],
        ["Intégrer le travail de cinq branches",
         "Branches parties de bases différentes (une depuis le commit initial), deux docker-compose, Java 17 vs 21.",
         "Fusions successives, un seul docker-compose à la racine, Java 21 partout, POM parent unique."],
        ["Contrats SOAP/gRPC entre équipes",
         "Client (Dons) écrit avant les serveurs : risque de divergence.",
         "Contrats en modules Maven partagés ; conventions écrites (faultCode Client + « Donneur inconnu »)."],
        ["Keycloak : realm obsolète",
         "Le realm n’est importé qu’au premier démarrage : un volume ancien gardait un autre secret et d’autres "
         "identifiants de comptes → inscription en échec, 403 « compte local introuvable ».",
         "Réimport du realm ; Dons relie désormais les comptes de démo à leur identifiant fixe même s’ils en "
         "avaient un ancien (test dédié)."],
        ["Kafka indisponible bloquait les requêtes",
         "Le producteur attend jusqu’à 60 s les métadonnées ; côté Inventaire, pendant l’appel gRPC.",
         "Attente bornée à 2 s et publication « best effort » journalisée dans les deux producteurs."],
        ["Erreurs SOAP mal classées",
         "Certains refus métier du registre étaient comptés comme des pannes par le circuit breaker.",
         "Traduction systématique des Faults Client en exceptions métier ignorées par le circuit."],
        ["Écarts front / back",
         "Pages Spring au format PagedModel (total imbriqué), routes « /hopital/* » sans paramètre id, date de "
         "péremption non liée à la collecte.",
         "Conversion de page dans le client API, identifiant transmis par l’aiguillage, péremption = collecte + 42 j."],
        ["Environnement Windows",
         "Port 8080 occupé par Oracle (TNSLSNR) ; fichiers verrouillés pendant la génération protobuf.",
         "Ports hôte remappés (Gateway 8082, Inventaire 8095) ; relance de la compilation."],
    ], [37 * mm, 63 * mm, 70 * mm], premiere_gras=True))

    # 9 ---------------------------------------------------------------
    h.append(PageBreak())
    h.append(p("9. Limites et pistes d’amélioration", "h1"))
    h.append(tableau([
        ["Limite actuelle", "Piste d’amélioration"],
        ["Pas de transaction distribuée : si l’Inventaire tombe après l’enregistrement officiel, le don est accepté "
         "sans poche ; la transaction locale reste ouverte pendant les appels SOAP/gRPC.",
         "Saga orchestrée avec états intermédiaires et compensation ; appels distants hors transaction."],
        ["Un événement publié pendant une panne de Kafka est perdu (publication après commit, sans stockage).",
         "Pattern <b>Outbox</b> : écrire l’événement en base dans la même transaction, puis le relayer."],
        ["Les dons EN_ATTENTE (registre en panne) ne sont pas rejoués automatiquement.",
         "Tâche planifiée qui re-vérifie l’éligibilité des dons en attente."],
        ["En mode dégradé, l’inscription est acceptée sans vérification d’identité.",
         "Statut « identité à vérifier » et revalidation au premier don (ou refus si la politique l’exige)."],
        ["La Gateway relaie le jeton sans le valider ; sécurité portée par Dons seul.",
         "Validation JWT et limitation de débit à la Gateway (défense en profondeur)."],
        ["Kafka : un seul broker, réplication 1, pas de file des messages en échec.",
         "3 brokers, réplication 3, <i>Dead Letter Topic</i> après N tentatives."],
        ["StreamStocks (streaming gRPC) et ConfirmerSortie sont implémentés mais pas utilisés : le front interroge "
         "le stock groupe par groupe.",
         "Exposer le flux au front (Server-Sent Events ou WebSocket via Dons) ; parcours « livraison » côté hôpital."],
        ["Tableau de bord hôpital : les compteurs par statut portent sur la première page (20 demandes).",
         "Endpoint de statistiques agrégées dans Dons."],
        ["Pas de HTTPS, secrets de démonstration, dates calculées en UTC dans les conteneurs.",
         "TLS sur la Gateway, coffre de secrets (Vault), fuseau horaire Africa/Tunis configuré."],
        ["Pas de simulateur de banques ni de tests de charge.",
         "Job de simulation dans Docker Compose ; campagne Gatling/k6 sur les parcours critiques."],
    ], [88 * mm, 82 * mm]))

    # 10 --------------------------------------------------------------
    h.append(Spacer(1, 8))
    h.append(KeepTogether([
        p("10. Conclusion", "h1"),
        p("HÉMA couvre les trois parcours du sujet — donneur, hôpital, banque — sur une architecture où chaque "
          "protocole a une justification métier : REST pour le navigateur, SOAP pour s’adapter au registre "
          "hérité, gRPC pour des échanges internes typés et bornés dans le temps, Kafka pour découpler les "
          "notifications, OAuth 2.0 / OIDC pour la sécurité. La plateforme a été validée par des tests à "
          "plusieurs niveaux, y compris en arrêtant réellement des services : elle continue de répondre en mode "
          "dégradé et se rétablit seule."),
        p("Le principal enseignement est que la difficulté d’une architecture distribuée ne tient pas aux "
          "protocoles eux-mêmes mais aux <b>frontières</b> : contrats partagés, traduction des erreurs, données "
          "de référence synchronisées entre services (identifiants Keycloak, codes de banque) et comportement en "
          "cas de panne. Les pistes prioritaires sont l’outbox pour fiabiliser les événements et une saga explicite "
          "pour le parcours du don."),
    ]))
    return h


def main():
    doc = SimpleDocTemplate(str(SORTIE), pagesize=A4, leftMargin=20 * mm, rightMargin=20 * mm,
                            topMargin=18 * mm, bottomMargin=20 * mm, title="HÉMA — Rapport du mini-projet SOA",
                            author="Équipe HÉMA", subject="Plateforme de coordination du don de sang")
    doc.build(histoire(), onFirstPage=lambda c, d: page_de_garde(c, d), onLaterPages=pied_de_page)
    print(f"Rapport généré : {SORTIE}")


if __name__ == "__main__":
    main()
