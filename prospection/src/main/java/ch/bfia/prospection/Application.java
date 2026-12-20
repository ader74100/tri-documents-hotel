package ch.bfia.prospection;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Petite app séparée : l'agent de prospection des hôtels. Rien n'est envoyé sans l'utilisateur. */
@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
