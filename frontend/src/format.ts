export const uuidPattern = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';

export function money(amount: number, currency: string) {
  const value = Object.is(amount, -0) ? 0 : amount;
  if (!/^[A-Z]{3}$/.test(currency)) return value.toFixed(2);
  return new Intl.NumberFormat(undefined, { style: 'currency', currency }).format(value);
}

export function date(value: string) {
  return new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value));
}
