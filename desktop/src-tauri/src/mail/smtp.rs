//! Sending through the account's SMTP server (TLS from the first byte or STARTTLS, never plain).

use anyhow::{bail, Context, Result};
use lettre::transport::smtp::authentication::Credentials;
use lettre::transport::smtp::client::{Tls, TlsParametersBuilder};
use lettre::{AsyncSmtpTransport, Tokio1Executor};
use std::time::Duration;

use crate::base::config::{AccountConfig, Security};

/// A transport for the account; `pass` must be filled.
pub fn transport(account: &AccountConfig) -> Result<AsyncSmtpTransport<Tokio1Executor>> {
    let smtp = &account.smtp;
    if !smtp.is_set() {
        bail!("No SMTP server set for this account");
    }
    let tls = TlsParametersBuilder::new(smtp.server.clone()).dangerous_accept_invalid_certs(account.allow_invalid_certs).build_native()?;
    let builder = AsyncSmtpTransport::<Tokio1Executor>::builder_dangerous(&smtp.server)
        .port(smtp.port)
        .tls(match smtp.security {
            Security::Ssl => Tls::Wrapper(tls),
            Security::Starttls => Tls::Required(tls),
        })
        .timeout(Some(Duration::from_secs(30)))
        .credentials(Credentials::new(account.smtp_login().to_string(), account.pass.clone()));
    Ok(builder.build())
}

/// Why Google refused the sign-in, if that is what went wrong.
pub fn refused(account: &AccountConfig, e: &lettre::transport::smtp::Error) -> Option<anyhow::Error> {
    super::google::refused(&account.smtp.server, e.is_permanent(), &e.to_string())
}

/// Connects and signs in without sending anything.
pub async fn test_connection(account: &AccountConfig) -> Result<String> {
    let t = transport(account)?;
    let ok = t.test_connection().await.map_err(|e| refused(account, &e).unwrap_or_else(|| e.into())).with_context(|| format!("SMTP {}:{} failed", account.smtp.server, account.smtp.port))?;
    if !ok {
        bail!("SMTP server {} did not answer", account.smtp.server);
    }
    Ok(crate::base::i18n::t("acc.test_smtp", &[("host", &account.smtp.server)]))
}
