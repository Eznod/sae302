package ihm;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

public class Fenetre extends JFrame {
    private JTextArea chatArea;
    private JTextField inputField;
    
    // Liste GAUCHE (Conversations actives)
    private DefaultListModel<String> conversationListModel;
    private JList<String> conversationList; 
    
    // Liste DROITE (Annuaire global)
    private DefaultListModel<String> annuaireListModel;
    private JList<String> annuaireList;

    private String cibleActuelle = "TOUT LE MONDE";
    private Socket socket;
    private PrintWriter out; 
    private Map<String, StringBuilder> historiques = new HashMap<>();
    private String pseudo; // Ajout du champ pseudo pour l'utiliser dans la classe interne

    public Fenetre(String pseudo, Socket s, final BufferedReader in, final PrintWriter out) {
        this.pseudo = pseudo; // On stocke le pseudo
        this.socket = s;
        this.out = out;
        historiques.put("TOUT LE MONDE", new StringBuilder("--- Salon Général ---\n"));

        setTitle("Chat SAE302 - Connecté : " + pseudo);
        setSize(1000, 600);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());

        addWindowListener(new WindowAdapter() { 
            @Override 
            public void windowClosing(WindowEvent e) { 
                quitter(); 
            } 
        });

        // --- NORD ---
        JPanel northPanel = new JPanel(new BorderLayout());
        northPanel.setBackground(new Color(32, 34, 37));
        final JLabel lblInfo = new JLabel("  Discussion : TOUT LE MONDE");
        lblInfo.setForeground(Color.WHITE);
        JButton btnLogout = new JButton("Déconnexion");
        northPanel.add(lblInfo, BorderLayout.WEST);
        northPanel.add(btnLogout, BorderLayout.EAST);
        add(northPanel, BorderLayout.NORTH);

        // OUEST : CONVERSATIONS
        JPanel westPanel = new JPanel(new BorderLayout());
        westPanel.setBackground(new Color(43, 45, 49));
        
        TitledBorder westBorder = BorderFactory.createTitledBorder("Connectés / Groupes");
        westBorder.setTitleColor(Color.WHITE);
        westPanel.setBorder(westBorder);
        
        conversationListModel = new DefaultListModel<>();
        conversationListModel.addElement("TOUT LE MONDE");
        conversationList = new JList<>(conversationListModel);
        conversationList.setBackground(new Color(43, 45, 49));
        conversationList.setForeground(Color.WHITE);
        westPanel.add(new JScrollPane(conversationList), BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new GridLayout(2, 1));
        JButton btnCreateGroup = new JButton("Créer Groupe");
        JButton btnInvite = new JButton("Inviter quelqu'un");
        btnPanel.add(btnCreateGroup);
        btnPanel.add(btnInvite);
        westPanel.add(btnPanel, BorderLayout.SOUTH);
        westPanel.setPreferredSize(new Dimension(180, 0));
        add(westPanel, BorderLayout.WEST);

        // EST : ANNUAIRE GLOBAL
        JPanel eastPanel = new JPanel(new BorderLayout());
        eastPanel.setBackground(new Color(43, 45, 49));
        
        TitledBorder eastBorder = BorderFactory.createTitledBorder("Annuaire");
        eastBorder.setTitleColor(Color.WHITE);
        eastPanel.setBorder(eastBorder);
        
        annuaireListModel = new DefaultListModel<>();
        annuaireList = new JList<>(annuaireListModel);
        annuaireList.setBackground(new Color(43, 45, 49));
        annuaireList.setForeground(Color.WHITE);
        eastPanel.add(new JScrollPane(annuaireList), BorderLayout.CENTER);
        eastPanel.setPreferredSize(new Dimension(180, 0));
        add(eastPanel, BorderLayout.EAST);

        // CENTRE : CHAT 
        chatArea = new JTextArea();
        chatArea.setBackground(new Color(49, 51, 56));
        chatArea.setForeground(Color.WHITE);
        chatArea.setEditable(false);
        add(new JScrollPane(chatArea), BorderLayout.CENTER);

        // SUD : INPUT 
        JPanel southPanel = new JPanel(new BorderLayout());
        inputField = new JTextField();
        JButton btnSend = new JButton("Envoyer");
        southPanel.add(inputField, BorderLayout.CENTER);
        southPanel.add(btnSend, BorderLayout.EAST);
        add(southPanel, BorderLayout.SOUTH);

        // 1. Bouton Créer Groupe
        btnCreateGroup.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String nom = JOptionPane.showInputDialog("Nom du groupe :");
                if (nom != null && !nom.trim().isEmpty()) {
                    out.println("CREATE_GROUP:" + nom.trim());
                }
            }
        });

        // 2. Bouton Inviter
        btnInvite.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!cibleActuelle.startsWith("#")) {
                    JOptionPane.showMessageDialog(Fenetre.this, "Sélectionnez un groupe d'abord !");
                    return;
                }
                String p = JOptionPane.showInputDialog("Pseudo à inviter dans " + cibleActuelle + " :");
                if (p != null && !p.trim().isEmpty()) {
                    out.println("INVITE:" + cibleActuelle + ":" + p.trim()); // trim permet de supprimer les espaces, les tabulations, les sauts de lignes
                }
            }
        });

        // 3. Liste des Conversations (ListSelectionListener)
        conversationList.addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    String selection = conversationList.getSelectedValue();
                    if (selection != null) {
                        changerConversation(selection);
                        annuaireList.clearSelection();
                    }
                }
            }
        });

        // 4. Liste de l'Annuaire (ListSelectionListener)
        annuaireList.addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    String selection = annuaireList.getSelectedValue();
                    if (selection != null) {
                        if (selection.equals(Fenetre.this.pseudo)) return; // Utilisation de this.pseudo
                        changerConversation(selection);
                        conversationList.clearSelection();
                    }
                }
            }
        });

        ActionListener actionEnvoi = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String texte = inputField.getText().trim();
                if (!texte.isEmpty()) {
                    out.println(cibleActuelle + ":" + texte);
                    String heure = new SimpleDateFormat("dd/MM HH:mm").format(new Date());
                    String monAffichage = "[Moi] : " + texte + " (" + heure + ")\n";
                    
                    if (!historiques.containsKey(cibleActuelle)) {
                        historiques.put(cibleActuelle, new StringBuilder());
                    }
                    historiques.get(cibleActuelle).append(monAffichage);
                    
                    chatArea.append(monAffichage);
                    chatArea.setCaretPosition(chatArea.getDocument().getLength());
                    inputField.setText("");
                }
            }
        };
        btnSend.addActionListener(actionEnvoi);
        inputField.addActionListener(actionEnvoi);

        // 6. Bouton Déconnexion
        btnLogout.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                quitter();
            }
        });
        
        demarrerReception(in);
        setLocationRelativeTo(null);
        setVisible(true);
    }

    private void changerConversation(String nouvelleCible) {
        cibleActuelle = nouvelleCible;
        this.setTitle("Chat SAE302 - Discussion : " + cibleActuelle);
        chatArea.setText(""); 
        out.println("GET_HISTORY:" + cibleActuelle);
        historiques.put(cibleActuelle, new StringBuilder());
    }

    private void quitter() {
        try { if (socket != null) socket.close(); } catch (IOException ex) {}
        this.dispose();
        new Connexion();
    }

    private void demarrerReception(final BufferedReader in) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String line;
                    while ((line = in.readLine()) != null) {
                        if (line.startsWith("UPDATE_LIST:")) {
                            final String[] elements = line.substring(12).split(",");
                            SwingUtilities.invokeLater(new Runnable() { 
                                @Override public void run() {
                                    String memoire = conversationList.getSelectedValue();
                                    conversationListModel.clear();
                                    conversationListModel.addElement("TOUT LE MONDE");
                                    for (String s : elements) if (!s.isEmpty()) conversationListModel.addElement(s);
                                    if (memoire != null && conversationListModel.contains(memoire)) conversationList.setSelectedValue(memoire, true);
                                }
                            });
                        } else if (line.startsWith("ANNUAIRE:")) {
                            final String[] elements = line.substring(9).split(",");
                            SwingUtilities.invokeLater(new Runnable() {
                                @Override public void run() {
                                    annuaireListModel.clear();
                                    for (String s : elements) if (!s.isEmpty()) annuaireListModel.addElement(s);
                                }
                            });
                        } else {
                            // ... logique messages ...
                            String dest = "", affichage = "";
                             if (line.startsWith("TOUT LE MONDE:")) {
                                String[] p = line.split(":", 3);
                                dest = "TOUT LE MONDE";
                                affichage = "[" + p[1] + "] : " + p[2] + "\n";
                            } else if (line.startsWith("#")) {
                                String[] p = line.split(":", 3);
                                dest = p[0];
                                affichage = "[" + p[1] + "] : " + p[2] + "\n";
                            } else {
                                String[] p3 = line.split(":", 3);
                                if (p3.length == 3) {
                                    dest = p3[0];
                                    affichage = "[" + p3[1] + "] : " + p3[2] + "\n";
                                } else {
                                    String[] p2 = line.split(":", 2);
                                    dest = p2[0];
                                    affichage = "[" + p2[0] + "] : " + p2[1] + "\n";
                                }
                            }

                            if (!dest.isEmpty()) {
                                if (!historiques.containsKey(dest)) historiques.put(dest, new StringBuilder());
                                historiques.get(dest).append(affichage);

                                final String txt = affichage;
                                final String d = dest;
                                SwingUtilities.invokeLater(new Runnable() {
                                    @Override public void run() {
                                        if (cibleActuelle.equals(d)) {
                                            chatArea.append(txt);
                                            chatArea.setCaretPosition(chatArea.getDocument().getLength());
                                        }
                                    }
                                });
                            }
                        }
                    }
                } catch (Exception e) {}
            }
        });
        t.start();
    }
}