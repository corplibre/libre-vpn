import { Pressable, StyleSheet, Text } from 'react-native';

export function Button({ label, onPress }: { label: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" style={styles.button} onPress={onPress}>
      <Text style={styles.label}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  button: { backgroundColor: '#1d4ed8', borderRadius: 8, paddingHorizontal: 16, paddingVertical: 10 },
  label: { color: '#fff', fontWeight: '600' },
});
