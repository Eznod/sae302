package serveur;

import java.io.*;
import java.net.*;
import java.sql.*;
import java.util.*;

import tools.Database;
import tools.Securite;
import tools.Horodatage;

/**
 * Classe principale du Serveur de Chat.
 * Gère les connexions entrantes, la diffusion des messages et les interactions avec la base de données.
 */
public class ServeurChat {

    private static final String HOST = "10.195.25.15:3306";
    private static final String USER = "22403502t";
    private static final String PASS = "SAE302lutiJcOmega";
    private static final String DB = "22403502t";

    // --- GESTION DES CLIENTS CONNECTÉS ---
    // Map stockant le Pseudo -> Le flux de sortie (pour envoyer des messages au client)
    private static Map<String, PrintWriter> clientsMap = new HashMap<>();
    // Map stockant le Pseudo -> L'ID utilisateur en base de données (pour les requêtes SQL)
    private static Map<String, Integer> usersIdMap = new HashMap<>();

    public static void main(String[] args) throws IOException {
        System.out.println("Serveur démarré sur le port 12345...");
        
        // Création du ServerSocket qui écoute sur le port 12345
        try (ServerSocket listener = new ServerSocket(12345)) {
            while (true) {
                // Attente bloquante d'une connexion client
                // Dès qu'un client se connecte, on lance un thread dédié (Handler) pour le gérer
                new Handler(listener.accept()).start();
            }
        }
    }

    // ENVOI LISTE GAUCHE (Connectés + Groupes)
    /**
     * Met à jour la liste affichée à gauche chez les clients.
     * Cette liste est personnalisée : elle contient les utilisateurs connectés + les groupes auxquels l'utilisateur appartient.
     */
    private static void envoyerMiseAJourListes() {
        List<String> connectes;
        
        // On copie la liste des connectés de manière thread-safe (synchronisée)
        synchronized (clientsMap) {
            connectes = new ArrayList<>(clientsMap.keySet());
        }

        // On parcourt chaque client connecté pour lui envoyer SA liste personnalisée
        synchronized (clientsMap) {
            for (String pseudoClient : clientsMap.keySet()) {
                PrintWriter out = clientsMap.get(pseudoClient);
                Integer idClient = usersIdMap.get(pseudoClient);

                if (out != null && idClient != null) {
                    // Création de la liste mixte : Connectés + Groupes de l'utilisateur
                    List<String> listePerso = new ArrayList<>(connectes);
                    listePerso.addAll(getGroupesDeLUtilisateur(idClient));
                    
                    // Envoi au client via le protocole "UPDATE_LIST:"
                    out.println("UPDATE_LIST:" + String.join(",", listePerso));
                }
            }
        }
    }

    // ENVOI LISTE DROITE (Annuaire Global) 
    /**
     * Envoie la liste de TOUS les utilisateurs inscrits en base de données.
     * Permet de voir qui existe même s'ils sont hors ligne.
     */
    private static void diffuserAnnuaireGlobal() {
        // On récupère TOUS les utilisateurs de la BDD
        List<String> tousLesUsers = recupererTousLesUtilisateursBDD();
        String messageAnnuaire = "ANNUAIRE:" + String.join(",", tousLesUsers);
        
        // Diffusion à tous les clients connectés
        synchronized (clientsMap) {
            for (PrintWriter writer : clientsMap.values()) {
                writer.println(messageAnnuaire);
            }
        }
    }

    // --- METHODES BDD LECTURE ---
    
    // Récupère la liste complète des pseudos inscrits dans la table UTILISATEUR
    private static List<String> recupererTousLesUtilisateursBDD() {
        List<String> users = new ArrayList<>();
        try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT pseudo FROM UTILISATEUR ORDER BY pseudo ASC")) {
            while (rs.next()) {
                users.add(rs.getString("pseudo"));
            }
        } catch (SQLException e) { e.printStackTrace(); }
        return users;
    }

    // Récupère les noms des groupes (ex: #Projet) auxquels un utilisateur appartient via la table de jointure MEMBRE_GROUPE
    private static List<String> getGroupesDeLUtilisateur(int idUser) {
        List<String> groupes = new ArrayList<>();
        String sql = "SELECT g.nom_groupe FROM GROUPE g JOIN MEMBRE_GROUPE mg ON g.id_groupe = mg.id_groupe WHERE mg.id_user = ?";
        try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idUser);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) groupes.add(rs.getString("nom_groupe"));
        } catch (SQLException e) { e.printStackTrace(); }
        return groupes;
    }

    // HANDLER CLIENT (THREAD) 
    /**
     * Thread gérant un client unique. S'occupe de l'authentification et de la boucle de réception des messages.
     */
    private static class Handler extends Thread {
        private Socket socket;
        private String pseudo;
        private int idUser;

        public Handler(Socket socket) { this.socket = socket; }

        @Override
        public void run() {
            try (
                // Flux d'entrée (recevoir du client) et de sortie (envoyer au client) en UTF-8
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
                PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"), true)
            ) {
                // PHASE 1 : LOGIN / REGISTER 
                String authLine = in.readLine();
                
                // Cas Connexion
                if (authLine != null && authLine.startsWith("LOGIN:")) {
                    String[] parts = authLine.split(":");
                    // Vérification BDD (login + mdp)
                    if (verifierUser(parts[1], parts[2])) {
                        out.println("AUTH_OK");
                        
                        // Enregistrement du client dans les Maps du serveur
                        synchronized (clientsMap) {
                            clientsMap.put(this.pseudo, out);
                            usersIdMap.put(this.pseudo, this.idUser);
                        }
                        
                        // Mises à jour des listes pour tout le monde
                        envoyerMiseAJourListes();
                        diffuserAnnuaireGlobal(); 
                    } else {
                        out.println("AUTH_FAILED");
                        return; // Arrêt du thread si échec
                    }
                } 
                // Cas Inscription
                else if (authLine != null && authLine.startsWith("REGISTER:")) {
                    String[] parts = authLine.split(":");
                    if (enregistrerUser(parts[1], parts[2])) {
                        out.println("REG_OK");
                        // Mise à jour de l'annuaire global car un nouvel user existe
                        diffuserAnnuaireGlobal();
                    }
                    else out.println("REG_FAILED");
                    return; // On déconnecte après inscription (l'utilisateur doit se reconnecter)
                }

                // --- PHASE 2 : BOUCLE DE DISCUSSION ---
                String input;
                while ((input = in.readLine()) != null) {
                    
                    // 1. Création de Groupe
                    if (input.startsWith("CREATE_GROUP:")) {
                        String nom = input.split(":")[1].trim();
                        if (!nom.startsWith("#")) nom = "#" + nom; // Convention : les groupes commencent par #
                        
                        if (creerGroupe(nom, this.idUser)) {
                            envoyerMiseAJourListes();
                            out.println(nom + ":Serveur:Groupe crée.");
                        } else {
                            out.println("TOUT LE MONDE:Serveur:Erreur création.");
                        }
                    } 
                    // 2. Invitation dans un groupe
                    else if (input.startsWith("INVITE:")) {
                        String[] parts = input.split(":", 3);
                        if (parts.length == 3) {
                            String nomGroupe = parts[1];
                            String pseudoCible = parts[2];
                            
                            // Résolution des IDs
                            int idGroupe = getIdGroupe(nomGroupe);
                            int idCible = getIdUserByPseudo(pseudoCible);
                            
                            if (idGroupe != -1 && idCible != -1) {
                                inviterUtilisateur(idGroupe, idCible);
                                envoyerMiseAJourListes(); // La cible doit voir le nouveau groupe apparaître
                                out.println(nomGroupe + ":Serveur:Invitation envoyée ! " + pseudoCible);
                            } else {
                                out.println(nomGroupe + ":Serveur:Erreur invitation.");
                            }
                        }
                    } 
                    // 3. Récupération de l'historique (quand on clique sur un contact/groupe)
                    else if (input.startsWith("GET_HISTORY:")) {
                        String cible = input.substring(12);
                        List<String> histo = recupererHistoriqueCible(cible, this.idUser);
                        for (String ligne : histo) out.println(ligne);
                    } 
                    // 4. Envoi de Message (Standard, Groupe ou Privé)
                    else {
                        String[] parts = input.split(":", 2);
                        if (parts.length == 2) {
                            String cible = parts[0];
                            String texte = parts[1];
                            Horodatage h = new Horodatage();

                            // Cas Groupe ou "Tout le monde"
                            if (cible.equals("TOUT LE MONDE") || cible.startsWith("#")) {
                                int idGroupe = 1; // Par défaut ID 1 = Tout le monde
                                if (cible.startsWith("#")) idGroupe = getIdGroupe(cible);
                                
                                if (idGroupe != -1) {
                                    List<Integer> membres = getMembresGroupe(idGroupe);
                                    
                                    // Vérification : l'expéditeur fait-il partie du groupe ?
                                    if (idGroupe == 1 || membres.contains(this.idUser)) {
                                        sauvegarderMessageGroupe(texte, h, idGroupe);
                                        broadcastGroupe(idGroupe, cible, this.pseudo, texte, h);
                                    } else {
                                        out.println(cible + ":Serveur:Accès refusé.");
                                    }
                                }
                            } 
                            // Cas Message Privé
                            else {
                                sauvegarderMessagePrive(texte, h, cible);
                                PrintWriter destOut = clientsMap.get(cible);
                                // Si le destinataire est connecté, on lui envoie direct
                                if (destOut != null) {
                                    destOut.println(this.pseudo + ":" + texte + " (" + h.getFormatLisible() + ")");
                                }
                                // Pas de clause "else" : si déconnecté, le message est juste stocké en BDD et sera vu via l'historique
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // Gestion silencieuse des erreurs de socket (déconnexion brutale)
            } finally {
                //  PHASE 3 : DECONNEXION 
                if (pseudo != null) {
                    System.out.println(pseudo + " s'est déconnecté.");
                    synchronized (clientsMap) {
                        clientsMap.remove(pseudo);
                        usersIdMap.remove(pseudo);
                    }
                    // On met à jour la liste des connectés pour les autres
                    envoyerMiseAJourListes();
                }
                try { socket.close(); } catch (IOException e) {}
            }
        }

        // Diffuse un message aux membres d'un groupe connectés
        private void broadcastGroupe(int idGroupe, String nomGroupe, String emetteur, String texte, Horodatage h) {
            List<Integer> membres = getMembresGroupe(idGroupe);
            
            synchronized (clientsMap) {
                // Parcours de tous les clients connectés
                for (Map.Entry<String, Integer> entry : usersIdMap.entrySet()) {
                    // Condition : Si c'est le canal public (1) OU si l'user fait partie du groupe
                    // ET ce n'est pas l'émetteur lui-même
                    if ((idGroupe == 1 || membres.contains(entry.getValue())) && !entry.getKey().equals(emetteur)) {
                        PrintWriter w = clientsMap.get(entry.getKey());
                        if (w != null) w.println(nomGroupe + ":" + emetteur + ":" + texte + " (" + h.getFormatLisible() + ")");
                    }
                }
            }
        }

        // --- BDD HELPERS (Méthodes utilitaires SQL) ---
        
        // Vérifie hash du mot de passe + login
        private boolean verifierUser(String login, String passwordClair) {
            String hash = Securite.hacher(passwordClair); // Utilise SHA-256 ou autre défini dans tools.Securite
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("SELECT id_user, pseudo FROM UTILISATEUR WHERE login=? AND motdepasse=?")) {
                ps.setString(1, login); ps.setString(2, hash);
                ResultSet rs = ps.executeQuery();
                if (rs.next()) {
                    this.idUser = rs.getInt("id_user");
                    this.pseudo = rs.getString("pseudo");
                    return true;
                }
            } catch (SQLException e) {}
            return false;
        }

        // Insère un nouvel utilisateur
        private boolean enregistrerUser(String login, String passwordClair) {
            String hash = Securite.hacher(passwordClair);
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("INSERT INTO UTILISATEUR (pseudo, login, motdepasse, date_inscription) VALUES (?, ?, ?, NOW())")) {
                ps.setString(1, login); ps.setString(2, login); ps.setString(3, hash);
                ps.executeUpdate();
                return true;
            } catch (SQLException e) { return false; }
        }

        // Crée un groupe et ajoute automatiquement le créateur dedans
        private boolean creerGroupe(String nom, int idCreateur) {
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("INSERT INTO GROUPE (nom_groupe) VALUES (?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, nom);
                ps.executeUpdate();
                ResultSet rs = ps.getGeneratedKeys(); // Récupère l'ID auto-généré du groupe
                if (rs.next()) {
                    inviterUtilisateur(rs.getInt(1), idCreateur);
                    return true;
                }
            } catch (SQLException e) {}
            return false;
        }

        // Ajoute un lien User <-> Groupe
        private void inviterUtilisateur(int idGroupe, int idUser) {
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 // IGNORE permet d'éviter l'erreur si l'utilisateur est déjà dans le groupe
                 PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO MEMBRE_GROUPE (id_groupe, id_user) VALUES (?, ?)")) {
                ps.setInt(1, idGroupe); ps.setInt(2, idUser);
                ps.executeUpdate();
            } catch (SQLException e) {}
        }

        // Trouve ID user via Pseudo
        private int getIdUserByPseudo(String pseudo) {
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("SELECT id_user FROM UTILISATEUR WHERE pseudo = ?")) {
                ps.setString(1, pseudo);
                ResultSet rs = ps.executeQuery();
                if (rs.next()) return rs.getInt("id_user");
            } catch (SQLException e) {}
            return -1;
        }

        // Trouve ID groupe via Nom
        private int getIdGroupe(String nom) {
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("SELECT id_groupe FROM GROUPE WHERE nom_groupe = ?")) {
                ps.setString(1, nom);
                ResultSet rs = ps.executeQuery();
                if (rs.next()) return rs.getInt("id_groupe");
            } catch (SQLException e) {}
            return -1;
        }

        // Récupère les IDs de tous les membres d'un groupe
        private List<Integer> getMembresGroupe(int idGroupe) {
            List<Integer> ids = new ArrayList<>();
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("SELECT id_user FROM MEMBRE_GROUPE WHERE id_groupe = ?")) {
                ps.setInt(1, idGroupe);
                ResultSet rs = ps.executeQuery();
                while (rs.next()) ids.add(rs.getInt("id_user"));
            } catch (SQLException e) {}
            return ids;
        }

        // Sauvegarde un message de groupe (id_canal rempli, id_destinataire NULL)
        private void sauvegarderMessageGroupe(String msg, Horodatage h, int idCanal) {
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("INSERT INTO MESSAGE (contenu, date_heure, id_expediteur, id_canal, id_destinataire) VALUES (?, ?, ?, ?, NULL)")) {
                ps.setString(1, msg); ps.setTimestamp(2, h.toSqlTimestamp());
                ps.setInt(3, this.idUser); ps.setInt(4, idCanal);
                ps.executeUpdate();
            } catch (SQLException e) { e.printStackTrace(); }
        }

        // Sauvegarde un message privé (id_canal NULL, id_destinataire rempli)
        private void sauvegarderMessagePrive(String msg, Horodatage h, String pseudoDest) {
            int idDest = getIdUserByPseudo(pseudoDest);
            if (idDest == -1) return;
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB);
                 PreparedStatement ps = c.prepareStatement("INSERT INTO MESSAGE (contenu, date_heure, id_expediteur, id_canal, id_destinataire) VALUES (?, ?, ?, NULL, ?)")) {
                ps.setString(1, msg); ps.setTimestamp(2, h.toSqlTimestamp());
                ps.setInt(3, this.idUser); ps.setInt(4, idDest);
                ps.executeUpdate();
            } catch (SQLException e) { e.printStackTrace(); }
        }

        // Récupère les 50 derniers messages pour une conversation donnée
        private List<String> recupererHistoriqueCible(String cible, int monId) {
            List<String> historique = new ArrayList<>();
            try (Connection c = Database.getConnection(HOST, USER, PASS, DB)) {
                
                // Cas Historique de Groupe
                if (cible.equals("TOUT LE MONDE") || cible.startsWith("#")) {
                    int idG = 1;
                    if (cible.startsWith("#")) idG = getIdGroupe(cible);
                    
                    PreparedStatement ps = c.prepareStatement("SELECT u.pseudo, m.contenu, m.date_heure FROM MESSAGE m JOIN UTILISATEUR u ON m.id_expediteur = u.id_user WHERE m.id_canal = ? ORDER BY m.date_heure DESC LIMIT 50");
                    ps.setInt(1, idG);
                    ResultSet rs = ps.executeQuery();
                    
                    // On stocke dans une liste temporaire pour inverser l'ordre (du plus vieux au plus récent)
                    List<String> temp = new ArrayList<>();
                    while (rs.next()) {
                        String prefix = (idG == 1) ? "TOUT LE MONDE" : cible;
                        temp.add(prefix + ":" + rs.getString("pseudo") + ":" + rs.getString("contenu") + " (" + new Horodatage(rs.getTimestamp("date_heure")).getFormatLisible() + ")");
                    }
                    for (int i = temp.size()-1; i>=0; i--) historique.add(temp.get(i));
                } 
                // Cas Historique Privé (A vers B OU B vers A)
                else {
                    int idAutre = getIdUserByPseudo(cible);
                    PreparedStatement ps = c.prepareStatement("SELECT u.pseudo, m.contenu, m.date_heure FROM MESSAGE m JOIN UTILISATEUR u ON m.id_expediteur = u.id_user WHERE m.id_canal IS NULL AND ((m.id_expediteur = ? AND m.id_destinataire = ?) OR (m.id_expediteur = ? AND m.id_destinataire = ?)) ORDER BY m.date_heure DESC LIMIT 50");
                    ps.setInt(1, monId); ps.setInt(2, idAutre); ps.setInt(3, idAutre); ps.setInt(4, monId);
                    ResultSet rs = ps.executeQuery();
                    List<String> temp = new ArrayList<>();
                    while (rs.next()) {
                        temp.add(cible + ":" + rs.getString("pseudo") + ":" + rs.getString("contenu") + " (" + new Horodatage(rs.getTimestamp("date_heure")).getFormatLisible() + ")");
                    }
                    for (int i = temp.size()-1; i>=0; i--) historique.add(temp.get(i));
                }
            } catch (Exception e) {}
            return historique;
        }
    }
}