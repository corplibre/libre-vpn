const en = {
  state: { disconnected: 'Disconnected', connecting: 'Connecting…', connected: 'Connected', failed: 'Failed' },
  managed: 'Configured by your administrator.',
  alwaysOn: 'Always-on VPN.',
  waiting: 'Waiting for configuration from your administrator.',
  notOwner: 'Your administrator has not assigned the VPN of this device to this app.',
  allow: 'Allow VPN',
  connect: 'Connect',
  disconnect: 'Disconnect',
  load: 'Load configuration file',
  remove: 'Delete',
  empty: 'No tunnels yet. Load a WireGuard configuration file.',
  problem: 'Configuration problem',
};

const ja: typeof en = {
  state: { disconnected: '未接続', connecting: '接続中…', connected: '接続しています', failed: '失敗' },
  managed: '管理者から配布された設定です。',
  alwaysOn: '常時接続です。',
  waiting: '管理者の設定を待っています。',
  notOwner: 'この端末の VPN は、このアプリの担当ではありません。',
  allow: 'VPN を許可',
  connect: '接続',
  disconnect: '切断',
  load: '設定ファイルを読み込む',
  remove: '削除',
  empty: '接続先がありません。WireGuard の設定ファイルを読み込んでください。',
  problem: '設定に問題があります',
};

const locale = Intl.DateTimeFormat().resolvedOptions().locale;

export const messages = locale.startsWith('ja') ? ja : en;

/** Error codes are shown as is, so that they can be reported to the administrator. */
export const describe = (code: string) => `${messages.problem} (${code})`;
