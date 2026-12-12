import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useState } from 'react';
import { AppState, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import LibreTunnel, { type Status } from './modules/libre-tunnel';
import { messages as m, describe } from './messages';

/**
 * Shows the tunnels. There are deliberately no input fields; where policy allows it,
 * the person can load a configuration file.
 */
export default function App() {
  const [status, setStatus] = useState<Status | null>(null);

  const refresh = useCallback(() => {
    LibreTunnel.refresh().then(setStatus);
  }, []);

  useEffect(() => {
    const changes = LibreTunnel.addListener('onChange', setStatus);
    // Also catches the return from the VPN consent dialog.
    const foreground = AppState.addEventListener('change', (s) => s === 'active' && refresh());
    const poll = setInterval(() => LibreTunnel.getStatus().then(setStatus), 3000);
    refresh();
    return () => {
      changes.remove();
      foreground.remove();
      clearInterval(poll);
    };
  }, [refresh]);

  if (!status) return <View style={styles.screen} />;

  const owner = status.slotOwner === 'vpn_app';
  const connected = status.state === 'connected';

  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <StatusBar style="dark" />
      <Text style={styles.title}>libre-vpn</Text>
      <Text style={styles.state} testID="state">
        {m.state[status.state]}
        {status.activeTunnel ? ` — ${status.activeTunnel}` : ''}
      </Text>
      {status.managed && <Text style={styles.note}>{m.managed}</Text>}
      {status.alwaysOn && <Text style={styles.note}>{m.alwaysOn}</Text>}
      {connected && (
        <Text style={styles.note}>
          ↓ {status.rxBytes} B ↑ {status.txBytes} B
        </Text>
      )}
      {!owner && <Text style={styles.warning}>{m.notOwner}</Text>}
      {status.error && <Text style={styles.warning}>{describe(status.error)}</Text>}

      {owner && status.needsPermission && (
        <Button label={m.allow} onPress={() => LibreTunnel.requestPermission()} />
      )}

      {status.tunnels.length === 0 && (
        <Text style={styles.note}>{status.allowUserProfiles ? m.empty : m.waiting}</Text>
      )}

      {status.tunnels.map((tunnel) => {
        const active = tunnel.name === status.activeTunnel;
        const selectable = status.allowSwitch || tunnel.name === status.selectedTunnel;
        return (
          <View key={tunnel.name} style={styles.row}>
            <View style={styles.name}>
              <Text style={styles.tunnel}>{tunnel.name}</Text>
              <Text style={styles.note}>{tunnel.protocol}</Text>
            </View>
            {owner && !active && selectable && (
              <Button label={m.connect} onPress={() => LibreTunnel.connect(tunnel.name).then(setStatus)} />
            )}
            {owner && active && status.allowUserDisconnect && (
              <Button label={m.disconnect} onPress={() => LibreTunnel.disconnect().then(setStatus)} />
            )}
            {tunnel.addedByUser && !active && (
              <Button label={m.remove} onPress={() => LibreTunnel.removeProfile(tunnel.name).then(setStatus)} />
            )}
          </View>
        );
      })}

      {status.allowUserProfiles && <Button label={m.load} onPress={() => LibreTunnel.pickProfile()} />}

      {status.problems.map((p, i) => (
        <Text key={i} style={styles.warning}>
          {p.tunnel ? `${p.tunnel}: ` : ''}
          {describe(p.code)}
        </Text>
      ))}
    </ScrollView>
  );
}

function Button({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" style={styles.button} onPress={onPress}>
      <Text style={styles.buttonLabel}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: '#fff' },
  content: { padding: 24, paddingTop: 64, gap: 12 },
  title: { fontSize: 28, fontWeight: '700' },
  state: { fontSize: 20 },
  note: { color: '#555' },
  warning: { color: '#a33' },
  row: { flexDirection: 'row', alignItems: 'center', borderTopWidth: 1, borderColor: '#ddd', paddingTop: 12, gap: 8 },
  name: { flex: 1 },
  tunnel: { fontSize: 18 },
  button: { backgroundColor: '#1d4ed8', borderRadius: 8, paddingHorizontal: 16, paddingVertical: 10 },
  buttonLabel: { color: '#fff', fontWeight: '600' },
});
