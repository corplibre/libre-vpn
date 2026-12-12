import { Modal, Pressable, StyleSheet, Text, View } from 'react-native';

export type MenuItem = { label: string; onPress: () => void };

/** A small menu in the top right corner. Tapping anywhere else closes it. */
export function Menu({ items, onClose }: { items: MenuItem[] | null; onClose: () => void }) {
  return (
    <Modal visible={items !== null} transparent animationType="fade" onRequestClose={onClose}>
      <Pressable style={styles.backdrop} onPress={onClose}>
        <View style={styles.menu}>
          {items?.map((item) => (
            <Pressable
              key={item.label}
              accessibilityRole="menuitem"
              style={styles.item}
              onPress={() => {
                onClose();
                item.onPress();
              }}
            >
              <Text style={styles.label}>{item.label}</Text>
            </Pressable>
          ))}
        </View>
      </Pressable>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: { flex: 1, alignItems: 'flex-end', paddingTop: 108, paddingRight: 16, backgroundColor: '#0002' },
  menu: { backgroundColor: '#fff', borderRadius: 12, paddingVertical: 4, minWidth: 220, elevation: 8 },
  item: { paddingHorizontal: 20, paddingVertical: 14 },
  label: { fontSize: 17 },
});
