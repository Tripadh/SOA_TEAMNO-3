import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';

const CART_KEY = 'apothecary_cart';
const CartContext = createContext(null);

function readStoredCart() {
  try {
    const parsed = JSON.parse(localStorage.getItem(CART_KEY) || '[]');
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function CartProvider({ children }) {
  const [items, setItems] = useState(readStoredCart);

  useEffect(() => {
    localStorage.setItem(CART_KEY, JSON.stringify(items));
  }, [items]);

  const addItem = useCallback((medicine, quantity = 1) => {
    setItems((previous) => {
      const stock = Number(medicine.stockQuantity) || 0;
      if (stock <= 0) return previous;

      const existing = previous.find((item) => item.medicineId === medicine.medicineId);
      if (existing) {
        return previous.map((item) =>
          item.medicineId === medicine.medicineId
            ? { ...item, quantity: Math.min(stock, item.quantity + quantity) }
            : item,
        );
      }

      return [
        ...previous,
        {
          medicineId: medicine.medicineId,
          name: medicine.name,
          price: Number(medicine.price),
          category: medicine.category,
          prescriptionRequired: Boolean(medicine.prescriptionRequired),
          stockQuantity: stock,
          quantity: Math.min(stock, quantity),
        },
      ];
    });
  }, []);

  const removeItem = useCallback((medicineId) => {
    setItems((previous) => previous.filter((item) => item.medicineId !== medicineId));
  }, []);

  const setQuantity = useCallback((medicineId, quantity) => {
    setItems((previous) =>
      previous.map((item) => {
        if (item.medicineId !== medicineId) return item;
        const stock = Number(item.stockQuantity) || 1;
        return { ...item, quantity: Math.max(1, Math.min(stock, quantity)) };
      }),
    );
  }, []);

  const clearCart = useCallback(() => setItems([]), []);

  const count = useMemo(() => items.reduce((total, item) => total + item.quantity, 0), [items]);
  const subtotal = useMemo(
    () => items.reduce((total, item) => total + item.price * item.quantity, 0),
    [items],
  );

  const value = useMemo(
    () => ({ items, addItem, removeItem, setQuantity, clearCart, count, subtotal }),
    [items, addItem, removeItem, setQuantity, clearCart, count, subtotal],
  );

  return <CartContext.Provider value={value}>{children}</CartContext.Provider>;
}

export function useCart() {
  const context = useContext(CartContext);
  if (!context) throw new Error('useCart must be used inside CartProvider');
  return context;
}
