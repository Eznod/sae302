package tools;

import java.io.Serializable;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class Horodatage implements Serializable {
    private LocalDateTime temps;

    // Constructeur 1 : Capture l'heure actuelle
    public Horodatage() {
        this.temps = LocalDateTime.now();
    }
    
    // Constructeur 2 : Reconstruit l'heure depuis la BDD
    public Horodatage(Timestamp sqlTime) {
        if (sqlTime != null) {
            this.temps = sqlTime.toLocalDateTime();
        } else {
            this.temps = LocalDateTime.now();
        }
    }

    // Affichage lisible
    public String getFormatLisible() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM HH:mm");
        return temps.format(formatter);
    }
    
    // Pour la sauvegarde SQL
    public Timestamp toSqlTimestamp() {
        return Timestamp.valueOf(this.temps);
    }
    
    @Override
    public String toString() {
        return getFormatLisible();
    }
}