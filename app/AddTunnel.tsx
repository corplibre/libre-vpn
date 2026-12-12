import { useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';

import { Button } from './Button';
import { messages as m } from './messages';
import { wireGuardConfig, type WireGuardFields } from './wireguard';

const empty: WireGuardFields = {
  privateKey: '',
  address: '',
  dns: '',
  publicKey: '',
  presharedKey: '',
  endpoint: '',
  allowedIps: '',
  keepalive: '25',
};

const order: (keyof WireGuardFields)[] = [
  'privateKey',
  'address',
  'dns',
  'publicKey',
  'presharedKey',
  'endpoint',
  'allowedIps',
  'keepalive',
];

/** Manual entry of a WireGuard connection. The native side validates and stores it. */
export function AddTunnel({ onAdd, onCancel }: { onAdd: (name: string, content: string) => void; onCancel: () => void }) {
  const [name, setName] = useState('');
  const [fields, setFields] = useState(empty);

  return (
    <View style={styles.form}>
      <Field label={m.fields.name} value={name} onChange={setName} />
      {order.map((key) => (
        <Field
          key={key}
          label={m.fields[key]}
          value={fields[key]}
          secret={key === 'privateKey' || key === 'presharedKey'}
          onChange={(value) => setFields((f) => ({ ...f, [key]: value }))}
        />
      ))}
      <View style={styles.actions}>
        <Button label={m.save} onPress={() => onAdd(name, wireGuardConfig(fields))} />
        <Button label={m.cancel} onPress={onCancel} />
      </View>
    </View>
  );
}

function Field(props: { label: string; value: string; secret?: boolean; onChange: (value: string) => void }) {
  return (
    <View>
      <Text style={styles.label}>{props.label}</Text>
      <TextInput
        accessibilityLabel={props.label}
        style={styles.input}
        value={props.value}
        onChangeText={props.onChange}
        secureTextEntry={props.secret}
        autoCapitalize="none"
        autoCorrect={false}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  form: { gap: 8, borderTopWidth: 1, borderColor: '#ddd', paddingTop: 12 },
  label: { color: '#555' },
  input: { borderWidth: 1, borderColor: '#bbb', borderRadius: 8, paddingHorizontal: 12, paddingVertical: 8 },
  actions: { flexDirection: 'row', gap: 8 },
});
