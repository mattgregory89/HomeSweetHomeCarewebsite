
package com.hshc.backend.collecteddata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.Arrays;
@Service
public class ConfirmationEmailService {

    private static final Logger logger =
            LoggerFactory.getLogger(ConfirmationEmailService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String notificationAddresses;

    public ConfirmationEmailService(
            JavaMailSender mailSender,
            @Value("${app.mail.from-address:no-reply@homesweethomecare.local}")
            String fromAddress,
            @Value("${app.mail.notification-addresses:}")
            String notificationAddresses) {

        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.notificationAddresses = notificationAddresses;
    }

    public boolean sendConfirmation(CollectedData data) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(data.getEmail());
            message.setSubject("We received your Home Sweet Home Care request");
            message.setText(
                    "Hello " + data.getFullName() + ",\n\n" +
                    "Thank you for contacting Home Sweet Home Care. " +
                    "Our team has received your message and will follow up shortly.\n\n" +
                    "Best,\nHome Sweet Home Care"
            );
            mailSender.send(message);
            return true;
        } catch (MailException | IllegalArgumentException ex) {
            logger.warn(
                    "Unable to send confirmation email for submission {} ({})",
                    data.getId(), ex.getClass().getSimpleName()
            );
            return false;
        }
    }

    public boolean sendBusinessNotification(CollectedData data) {
        try {
            String[] recipients = notificationAddresses == null ? new String[0]
                    : Arrays.stream(notificationAddresses.split(","))
                    .map(String::trim)
                    .filter(address -> !address.isEmpty())
                    .toArray(String[]::new);
            if (recipients.length == 0) {
                logger.warn("Business notification addresses are not configured");
                return false;
            }

            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(recipients);
            message.setSubject("New Home Sweet Home Care inquiry #" + data.getId());
            message.setText(
                    "A new inquiry has been submitted through the website.\n\n" +
                    "Inquiry reference: #" + data.getId() + "\n" +
                    "Name: " + data.getFullName() + "\n" +
                    "Email: " + data.getEmail() + "\n" +
                    "Phone: " + data.getPhone() + "\n\n" +
                    "Log in to the admin dashboard to review the inquiry."
            );
            mailSender.send(message);
            return true;
        } catch (MailException | IllegalArgumentException ex) {
            logger.warn(
                    "Unable to send business notification for submission {} ({})",
                    data.getId(), ex.getClass().getSimpleName()
            );
            return false;
        }
    }
}
