import { NativeModule, requireNativeModule } from 'expo';

export type TunnelState = 'disconnected' | 'connecting' | 'connected' | 'failed';

export type Status = {
  managed: boolean;
  slotOwner: 'vpn_app' | 'embedded' | 'external' | 'none';
  state: TunnelState;
  activeTunnel: string | null;
  selectedTunnel: string | null;
  error: string | null;
  needsPermission: boolean;
  alwaysOn: boolean;
  allowSwitch: boolean;
  allowUserDisconnect: boolean;
  tunnels: { name: string; protocol: string }[];
  problems: { tunnel: string | null; code: string }[];
  rxBytes: number;
  txBytes: number;
};

declare class LibreTunnelModule extends NativeModule<{ onChange(status: Status): void }> {
  refresh(): Promise<Status>;
  getStatus(): Promise<Status>;
  connect(name: string): Promise<Status>;
  disconnect(): Promise<Status>;
  requestPermission(): Promise<void>;
}

export default requireNativeModule<LibreTunnelModule>('LibreTunnel');
