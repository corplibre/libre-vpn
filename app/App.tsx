import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useState } from 'react';
import { AppState, Linking, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import { AddTunnel } from './AddTunnel';
import { Button } from './Button';
import LibreTunnel, { type Status } from './modules/libre-tunnel';
import { Menu, type MenuItem } from './Menu';
import { messages as m, describe } from './messages';

const PROJECT_URL = 'https://www.re-x.info/projects/libre-corp/';

/**
 * The state and the connections; only what is needed at the moment. Where policy allows it (always
 * on an unmanaged device), the button in the top right adds one from a file or by typing it in.
 */
export default function App() {
  const [status, setStatus] = useState<Status | null>(null);

  const [adding, setAdding] = useState(false);
  const [menu, setMenu] = useState<MenuItem[] | null>(null);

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
    <ScrollView style={styles.screen} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      <StatusBar style="dark" />
      <View style={styles.header}>
        <Text style={styles.title}>libre-vpn</Text>
        {!adding && (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={status.allowUserProfiles ? m.add : m.more}
            style={styles.add}
            onPress={() =>
              setMenu([
                ...(status.allowUserProfiles
                  ? [
                      { label: m.load, onPress: () => void LibreTunnel.pickProfile() },
                      { label: m.manual, onPress: () => setAdding(true) },
                    ]
                  : []),
                { label: m.about, onPress: () => void Linking.openURL(PROJECT_URL) },
              ])
            }
          >
            <Text style={styles.addLabel}>{status.allowUserProfiles ? '＋' : '⋯'}</Text>
          </Pressable>
        )}
      </View>
      <Menu items={menu} onClose={() => setMenu(null)} />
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
        <Text style={styles.empty}>{status.allowUserProfiles ? m.empty : m.waiting}</Text>
      )}

      {status.tunnels.map((tunnel) => {
        const active = tunnel.name === status.activeTunnel;
        const selectable = status.allowSwitch || tunnel.name === status.selectedTunnel;
        return (
          <Pressable
            key={tunnel.name}
            style={styles.row}
            // Deleting is rare, so it stays out of sight until the row is held.
            onLongPress={
              tunnel.addedByUser && !active
                ? () =>
                    setMenu([
                      {
                        label: m.remove,
                        onPress: () => void LibreTunnel.removeProfile(tunnel.name).then(setStatus),
                      },
                    ])
                : undefined
            }
          >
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
          </Pressable>
        );
      })}

      {status.allowUserProfiles && adding && (
        <AddTunnel
          onCancel={() => setAdding(false)}
          onAdd={(name, content) =>
            LibreTunnel.addProfile(name, content).then((next) => {
              setStatus(next);
              // A rejected entry stays on screen so that it can be corrected.
              if (!next.error) setAdding(false);
            })
          }
        />
      )}

      {status.problems.map((p, i) => (
        <Text key={i} style={styles.warning}>
          {p.tunnel ? `${p.tunnel}: ` : ''}
          {describe(p.code)}
        </Text>
      ))}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: '#fff' },
  content: { padding: 24, paddingTop: 64, gap: 12 },
  header: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  title: { fontSize: 28, fontWeight: '700' },
  add: { paddingHorizontal: 12, paddingVertical: 4 },
  addLabel: { fontSize: 28, color: '#1d4ed8' },
  empty: { color: '#555', textAlign: 'center', paddingVertical: 96 },
  state: { fontSize: 20 },
  note: { color: '#555' },
  warning: { color: '#a33' },
  row: { flexDirection: 'row', alignItems: 'center', borderTopWidth: 1, borderColor: '#ddd', paddingTop: 12, gap: 8 },
  name: { flex: 1 },
  tunnel: { fontSize: 18 },
});
