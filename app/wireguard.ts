export type WireGuardFields = {
  privateKey: string;
  address: string;
  dns: string;
  publicKey: string;
  presharedKey: string;
  endpoint: string;
  allowedIps: string;
  keepalive: string;
};

/** wg-quick text from the form. Empty fields are left out, and a value cannot add lines. */
export function wireGuardConfig(f: WireGuardFields): string {
  const line = (key: string, value: string) => {
    // A Japanese keyboard can produce full width letters and digits.
    const clean = value.normalize('NFKC').replace(/[\r\n#]/g, '').trim();
    return clean ? `${key} = ${clean}\n` : '';
  };
  return (
    '[Interface]\n' +
    line('PrivateKey', f.privateKey) +
    line('Address', f.address) +
    line('DNS', f.dns) +
    '\n[Peer]\n' +
    line('PublicKey', f.publicKey) +
    line('PresharedKey', f.presharedKey) +
    line('Endpoint', f.endpoint) +
    line('AllowedIPs', f.allowedIps) +
    line('PersistentKeepalive', f.keepalive)
  );
}
