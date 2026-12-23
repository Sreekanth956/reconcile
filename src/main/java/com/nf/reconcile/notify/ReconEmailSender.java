package com.nf.reconcile.notify;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

public class ReconEmailSender {

    public static void sendReconReport(
            Properties configProps,
            List<String> recipients,
            String subject,
            String bodyText,
            Path attachmentPath
    ) {
        if (recipients == null || recipients.isEmpty()) {
            System.out.println("Email skipped: No recipients configured.");
            return;
        }

        String host = configProps.getProperty("mail.smtp.host", "localhost").trim();
        String port = configProps.getProperty("mail.smtp.port", "25").trim();
        String from = configProps.getProperty("mail.from", "recon-bot@company.com").trim();
        String user = configProps.getProperty("mail.smtp.user", "").trim();
        String pass = configProps.getProperty("mail.smtp.password", "").trim();

        Properties mailProps = new Properties();
        mailProps.put("mail.smtp.host", host);
        mailProps.put("mail.smtp.port", port);

        Session session;
        if (!user.isEmpty()) {
            mailProps.put("mail.smtp.auth", "true");
            mailProps.put("mail.smtp.starttls.enable", "true");
            session = Session.getInstance(mailProps, new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(user, pass);
                }
            });
        } else {
            session = Session.getInstance(mailProps);
        }

        try {
            Message message = new MimeMessage(session);
            message.setFrom(new InternetAddress(from));
            for (String to : recipients) {
                message.addRecipient(Message.RecipientType.TO, new InternetAddress(to.trim()));
            }
            message.setSubject(subject);

            MimeBodyPart textPart = new MimeBodyPart();
            textPart.setText(bodyText);

            Multipart multipart = new MimeMultipart();
            multipart.addBodyPart(textPart);

            if (attachmentPath != null && attachmentPath.toFile().exists()) {
                MimeBodyPart attachmentPart = new MimeBodyPart();
                attachmentPart.attachFile(attachmentPath.toFile());
                multipart.addBodyPart(attachmentPart);
            }

            message.setContent(multipart);
            Transport.send(message);
            System.out.println("Reconciliation email sent to: " + String.join(", ", recipients));
        } catch (Exception e) {
            System.err.println("Failed to send reconciliation email: " + e.getMessage());
        }
    }
}
