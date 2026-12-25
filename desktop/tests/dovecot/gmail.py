"""Makes the local Dovecot test server look like Gmail where Maillet cares: a TLS proxy on 127.0.0.1:31994 that announces
X-GM-EXT-1 and answers for X-GM-MSGID. Mails with the same Message-ID have the same X-GM-MSGID, the worst case for a draft and
the mail sent from it. Runs until it is killed; needs openssl for its throwaway certificate."""
import imaplib, os, re, socket, ssl, subprocess, tempfile, threading, zlib

ANY = ssl.create_default_context(); ANY.check_hostname = False; ANY.verify_mode = ssl.CERT_NONE
DOVECOT = ('127.0.0.1', 31993)
LISTEN = ('127.0.0.1', 31994)

def own():
    m = imaplib.IMAP4_SSL(*DOVECOT, ssl_context=ANY)
    m.login('test@maillet.example', 'testpass')
    return m

def ids(folder):
    """X-GM-MSGID by UID for a folder."""
    m = own()
    try:
        m.select(folder, readonly=True)
        out = {}
        for uid in m.uid('SEARCH', 'ALL')[1][0].split():
            head = m.uid('FETCH', uid, '(BODY.PEEK[HEADER.FIELDS (MESSAGE-ID)])')[1][0][1]
            out[int(uid)] = zlib.crc32(head.split(b':', 1)[-1].strip())
        return out
    finally:
        m.logout()

def serve(raw, tls):
    client = tls.wrap_socket(raw, server_side=True)
    server = ANY.wrap_socket(socket.create_connection(DOVECOT))
    folder = 'INBOX'

    def answers():
        for line in server.makefile('rb'):
            if line.startswith(b'* CAPABILITY'):
                line = line.rstrip() + b' X-GM-EXT-1\r\n'
            client.sendall(line)
        client.close()
    threading.Thread(target=answers, daemon=True).start()

    for line in client.makefile('rb'):
        text = line.decode(errors='replace').strip()
        if m := re.match(r'\S+ SELECT (.+)$', text):
            folder = m[1]
        if m := re.match(r'(\S+) UID FETCH (\d+) .*X-GM-MSGID', text):
            client.sendall(f'* 1 FETCH (UID {m[2]} X-GM-MSGID {ids(folder)[int(m[2])]})\r\n{m[1]} OK done\r\n'.encode())
        elif m := re.match(r'(\S+) UID SEARCH X-GM-MSGID (\d+)', text):
            found = ''.join(f' {uid}' for uid, i in ids(folder).items() if i == int(m[2]))
            client.sendall(f'* SEARCH{found}\r\n{m[1]} OK done\r\n'.encode())
        else:
            server.sendall(line)
    server.close()

with tempfile.TemporaryDirectory() as d:
    key, cert = os.path.join(d, 'key.pem'), os.path.join(d, 'cert.pem')
    subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2', '-subj', '/CN=localhost', '-keyout', key, '-out', cert], check=True, capture_output=True)
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(cert, key)
listener = socket.create_server(LISTEN)
print('ready', flush=True)
while True:
    threading.Thread(target=serve, args=(listener.accept()[0], tls), daemon=True).start()
