package tools;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public class Securite {
    
    // Fonction de hachage (SHA-256)
    public static String hacher(String motDePasse) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encodedhash = digest.digest(motDePasse.getBytes(StandardCharsets.UTF_8));
            
            // Conversion des bytes en texte hexadécimal
            StringBuilder hexString = new StringBuilder();
            for (byte b : encodedhash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }
}