import { Injectable } from '@angular/core';

export interface DatosTarjeta {
  numero: string;
  vencimiento: string; // MM/AA
  cvv: string;
  titular: string;
}

export type MarcaTarjeta = 'VISA' | 'MASTERCARD' | 'AMEX' | 'DINERS';

/** Tarjetas de prueba que acepta la pasarela en modo de pruebas (cualquier fecha futura y CVV). */
export const TARJETAS_DE_PRUEBA = [
  { numero: '4111 1111 1111 1111', resultado: 'Visa aprobada' },
  { numero: '5555 5555 5555 4444', resultado: 'Mastercard aprobada' },
  { numero: '4000 0000 0000 0002', resultado: 'Rechazada: fondos insuficientes' },
  { numero: '4000 0000 0000 0069', resultado: 'Rechazada por el banco emisor' },
];

/**
 * Formulario de pago de la pasarela en modo de pruebas. Convierte la tarjeta en un token dentro del
 * navegador: el número, la fecha y el CVV nunca se envían a la API ni se guardan. La API solo recibe
 * el token y lo cobra con la pasarela (PasarelaPago en el backend).
 *
 * Con un proveedor real (Culqi, Izipay, Mercado Pago) esta clase se reemplaza por su formulario de
 * pago, que hace lo mismo en sus servidores y devuelve su propio token.
 */
@Injectable({ providedIn: 'root' })
export class PasarelaPruebasService {
  /** Devuelve el token de un solo uso, o lanza un Error con el motivo si los datos no son válidos. */
  async tokenizar(datos: DatosTarjeta): Promise<string> {
    const numero = datos.numero.replace(/\D/g, '');
    const problema = validarTarjeta({ ...datos, numero });
    if (problema) {
      throw new Error(problema);
    }
    // Simula la llamada al servidor del proveedor.
    await new Promise((resolver) => setTimeout(resolver, 400));
    const marca = marcaDe(numero)!;
    return `tkn_test_${marca}_${numero.slice(-4)}_${aleatorio(12)}`;
  }
}

/** Devuelve el primer problema de los datos de la tarjeta, o una cadena vacía si son válidos. */
export function validarTarjeta(datos: DatosTarjeta, hoy = new Date()): string {
  const numero = datos.numero.replace(/\D/g, '');
  const marca = marcaDe(numero);
  if (!marca || numero.length < 14 || numero.length > 16 || !pasaLuhn(numero)) {
    return 'El número de tarjeta no es válido.';
  }
  const fecha = /^(\d{2})\/(\d{2})$/.exec(datos.vencimiento.trim());
  const mes = fecha ? Number(fecha[1]) : 0;
  if (!fecha || mes < 1 || mes > 12) {
    return 'La fecha de vencimiento debe tener el formato MM/AA.';
  }
  const anio = 2000 + Number(fecha[2]);
  if (anio < hoy.getFullYear() || (anio === hoy.getFullYear() && mes < hoy.getMonth() + 1)) {
    return 'La tarjeta está vencida.';
  }
  if (!new RegExp(marca === 'AMEX' ? '^\\d{4}$' : '^\\d{3}$').test(datos.cvv.trim())) {
    return marca === 'AMEX'
      ? 'El CVV de American Express tiene 4 dígitos.'
      : 'El CVV tiene 3 dígitos.';
  }
  if (datos.titular.trim().length < 3) {
    return 'Ingrese el nombre del titular como figura en la tarjeta.';
  }
  return '';
}

export function marcaDe(numero: string): MarcaTarjeta | null {
  if (/^4/.test(numero)) return 'VISA';
  if (/^(5[1-5]|2[2-7])/.test(numero)) return 'MASTERCARD';
  if (/^3[47]/.test(numero)) return 'AMEX';
  if (/^3(0[0-5]|[68])/.test(numero)) return 'DINERS';
  return null;
}

/** Algoritmo de Luhn: detecta errores de digitación en el número de la tarjeta. */
export function pasaLuhn(numero: string): boolean {
  let suma = 0;
  for (let i = 0; i < numero.length; i++) {
    let digito = Number(numero[numero.length - 1 - i]);
    if (i % 2 === 1) {
      digito *= 2;
      if (digito > 9) digito -= 9;
    }
    suma += digito;
  }
  return suma % 10 === 0;
}

function aleatorio(largo: number): string {
  const caracteres = 'abcdefghijklmnopqrstuvwxyz0123456789';
  const valores = crypto.getRandomValues(new Uint32Array(largo));
  return Array.from(valores, (v) => caracteres[v % caracteres.length]).join('');
}
