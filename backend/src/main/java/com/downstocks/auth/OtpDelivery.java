package com.downstocks.auth;

import com.downstocks.user.Identity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Sends one-time codes. Email goes through SMTP when spring.mail.host is set (Gmail, Resend, SES all
 * speak SMTP). SMS needs an Indian DLT-registered provider; until one is configured, codes for
 * phones are only written to the log, which is what local testing uses.
 */
@Component
public class OtpDelivery {
  private static final Logger log = LoggerFactory.getLogger(OtpDelivery.class);

  private final ObjectProvider<JavaMailSender> mail;
  private final String mailHost;
  private final String from;
  private final boolean logCodes;
  private final String smsProvider;

  public OtpDelivery(ObjectProvider<JavaMailSender> mail, @Value("${spring.mail.host:}") String mailHost,
      @Value("${downstocks.mail.from:DownStocks <no-reply@localhost>}") String from,
      @Value("${downstocks.auth.log-codes:false}") boolean logCodes,
      @Value("${downstocks.sms.provider:}") String smsProvider) {
    this.mail = mail;
    this.mailHost = mailHost;
    this.from = from;
    this.logCodes = logCodes;
    this.smsProvider = smsProvider;
  }

  public boolean canSend(Identity.Type type) {
    if (logCodes) return true;
    return type == Identity.Type.EMAIL ? !mailHost.isBlank() : !smsProvider.isBlank();
  }

  public void send(Identity.Contact to, String code) {
    if (logCodes) {
      // Local and test only (downstocks.auth.log-codes=true): lets you sign in without a mail server.
      log.warn("One-time code for {}: {}", to.value(), code);
      return;
    }
    if (to.type() == Identity.Type.EMAIL) {
      SimpleMailMessage m = new SimpleMailMessage();
      m.setFrom(from);
      m.setTo(to.value());
      m.setSubject(code + " is your DownStocks code");
      m.setText("Your DownStocks code is " + code + ".\n\nIt works for 5 minutes. If you didn't ask for it, ignore this email.\n\n"
          + "DownStocks is a paper-trading practice site. Virtual money only.");
      mail.getObject().send(m);
    } else {
      throw new IllegalStateException("SMS codes are not available yet. Use your email instead.");
    }
  }
}
