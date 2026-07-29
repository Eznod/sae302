package ihm;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.*;

public class Connexion extends JFrame {
    private JTextField txtUser;
    private JPasswordField txtPass;

    public Connexion() {
        setTitle("Acc�s Chat SAE302");
        setSize(350, 280);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLayout(new BorderLayout());

        // Header
        JPanel northPanel = new JPanel();
        northPanel.setBackground(new Color(43, 45, 49));
        JLabel title = new JLabel("MESSAGERIE");
        title.setForeground(Color.WHITE);
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        northPanel.add(title);
        add(northPanel, BorderLayout.NORTH);

        // Formulaire
        JPanel centerPanel = new JPanel(new GridLayout(2, 2, 5, 15));
        centerPanel.setBorder(BorderFactory.createEmptyBorder(30, 30, 10, 30));
        txtUser = new JTextField();
        txtPass = new JPasswordField();
        
        centerPanel.add(new JLabel("Login :"));
        centerPanel.add(txtUser);
        centerPanel.add(new JLabel("Password :"));
        centerPanel.add(txtPass);
        add(centerPanel, BorderLayout.CENTER);

        // Boutons
        JPanel southPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 20, 20));
        JButton btnLogin = new JButton("Connexion");
        JButton btnRegister = new JButton("Inscription");
        
        southPanel.add(btnLogin);
        southPanel.add(btnRegister);
        add(southPanel, BorderLayout.SOUTH);


        
        // Action pour le bouton Login
        btnLogin.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                envoyerAction("LOGIN");
            }
        });

        // Action pour le bouton Register
        btnRegister.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                envoyerAction("REGISTER");
            }
        });

        setLocationRelativeTo(null);
        setVisible(true);
    }

    private void envoyerAction(String type) {
        String user = txtUser.getText().trim();
        String pass = new String(txtPass.getPassword()).trim();

        if (user.isEmpty() || pass.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Veuillez remplir tous les champs.");
            return;
        }

        try {
            Socket s = new Socket("localhost", 12345);
            PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), "UTF-8"), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));

            // Envoi de la commande au serveur (le mot de passe part en clair ici, le serveur le hachera)
            out.println(type + ":" + user + ":" + pass);

            if (type.equals("LOGIN")) {
                String reponse = in.readLine();
                if ("AUTH_OK".equals(reponse)) {
                    // On passe le relais à la fenêtre principale
                    new Fenetre(user, s, in, out);
                    this.dispose();
                } else {
                    JOptionPane.showMessageDialog(this, "Echec de la connexion.");
                    s.close();
                }
            } else {
                // Pour REGISTER
                String reponse = in.readLine();
                if ("REG_OK".equals(reponse)) {
                    JOptionPane.showMessageDialog(this, "Compte crée ! Vous pouvez vous connecter.");
                } else {
                    JOptionPane.showMessageDialog(this, "Erreur lors de l'inscription (Login déjà pris ?)");
                }
                s.close();
            }
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Erreur : Serveur hors ligne.");
        }
    }

    public static void main(String[] args) {
     
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                new Connexion();
            }
        });
    }
}