package com.hshc.backend.employment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Arrays;

@Service
public class EmploymentEmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmploymentEmailService.class);
    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String notificationAddresses;

    public EmploymentEmailService(
            JavaMailSender mailSender,
            @Value("${app.mail.from-address:no-reply@homesweethomecare.local}") String fromAddress,
            @Value("${app.mail.notification-addresses:}") String notificationAddresses) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.notificationAddresses = notificationAddresses;
    }

    public boolean sendApplicantConfirmation(EmploymentApplication application) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(application.getEmail());
            message.setSubject("We received your Home Sweet Home Care employment application");
            message.setText("Hello " + application.getFirstName() + ",\n\n"
                    + "Thank you for your interest in joining Home Sweet Home Care. We have received your employment "
                    + "application, and our team will review your information.\n\n"
                    + "If your qualifications and availability align with our current opportunities, we will contact you "
                    + "regarding the next steps.\n\nThank you for considering Home Sweet Home Care.\n\n"
                    + "Best,\nHome Sweet Home Care");
            return send(message, application.getId(), "applicant confirmation");
        } catch (IllegalArgumentException ex) {
            logger.warn("Unable to prepare employment applicant confirmation for application {} ({})",
                    application.getId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    public boolean sendBusinessNotification(EmploymentApplication application) {
        try {
            String[] recipients = notificationAddresses == null ? new String[0]
                    : Arrays.stream(notificationAddresses.split(","))
                    .map(String::trim)
                    .filter(address -> !address.isEmpty())
                    .toArray(String[]::new);
            if (recipients.length == 0) {
                logger.warn("Employment notification addresses are not configured");
                return false;
            }
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(recipients);
            message.setSubject("New Home Sweet Home Care employment application #"
                    + EmploymentApplicationService.reference(application.getId()));
            message.setText("A new employment application is ready for review.\n\n"
                    + "Application reference: " + EmploymentApplicationService.reference(application.getId()) + "\n"
                    + "Applicant: " + application.getFirstName() + " " + application.getLastName() + "\n"
                    + "Position: " + application.getPosition() + "\n"
                    + "Submitted: " + application.getSubmittedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    + "\n\nSign in to the admin dashboard to review the application.");
            return send(message, application.getId(), "business notification");
        } catch (IllegalArgumentException ex) {
            logger.warn("Unable to prepare employment business notification for application {} ({})",
                    application.getId(), ex.getClass().getSimpleName());
            return false;
        }
    }

    private boolean send(SimpleMailMessage message, Long id, String type) {
        try {
            mailSender.send(message);
            return true;
        } catch (MailException | IllegalArgumentException ex) {
            logger.warn("Unable to send employment {} for application {} ({})",
                    type, id, ex.getClass().getSimpleName());
            return false;
        }
    }
}
