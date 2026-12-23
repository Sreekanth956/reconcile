package com.nf.reconcile.notify;

import com.nf.reconcile.core.DynamicConnectionManager;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

public class ReconEmailSender {

    public static void sendReconReport(
            DynamicConnectionManager configManager,
            List<String> recipients,
            String subject,
            String bodyText,
            Path attachmentPath
    ) {
        if (recipients == null || recipients.isEmpty()) {
            System.out.println("Email skipped: No recipients configured.");
            return;
        }

        String host = configManager.getConfig("mail.smtp.host", "localhost");
        String port = configManager.getConfig("mail.smtp.port", "25");
        String from = configManager.getConfig("mail.from", "recon-noreply@company.com");
        String user = configManager.getConfig("mail.smtp.user", "");
        String pass = configManager.getConfig("mail.smtp.password", "");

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