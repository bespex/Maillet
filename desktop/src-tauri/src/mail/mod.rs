//! The mail core: checking mailboxes, keeping the unread mails, reading and
//! moving them. Knows nothing about individual features.
pub mod classify;
pub mod google;
pub mod imap;
pub mod invite;
pub mod model;
pub mod moments;
pub mod parse;
pub mod providers;
pub mod queue;
pub mod roles;
pub mod sanitize;
pub mod search;
pub mod send;
pub mod smtp;
pub mod store;
pub mod unsubscribe;
pub mod utf7;
