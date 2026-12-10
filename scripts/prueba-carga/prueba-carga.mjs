// Prueba de carga de la API (RNF1, RNF4 y RNF7). Solo necesita Node.js 20 o superior: no instala nada.
//
// Uso (con el backend corriendo en PostgreSQL):
//   node scripts/prueba-carga/prueba-carga.mjs
// Variables opcionales: API (por defecto http://localhost:8081), ADMIN_USUARIO, ADMIN_CLAVE,
// PRODUCTOS (5000), USUARIOS (20), BUSQUEDAS (25 por usuario), VENTAS (10 por usuario).
//
// Qué hace:
//   1. Carga productos de prueba hasta tener PRODUCTOS en total, cada uno con stock por una entrada en el kardex.
//   2. Crea USUARIOS vendedores de prueba y les abre la caja.
//   3. Búsqueda: todos los vendedores buscan a la vez (RNF1: menos de 1 s).
//   4. Ventas: todos registran boletas a la vez (RNF1: menos de 2 s; RNF7: 20 usuarios simultáneos).
//   5. Última unidad: todos intentan vender la misma última unidad a la vez (RNF4: el stock no queda negativo).
//   6. Escribe resultados-prueba-carga.md y resultados-prueba-carga.json en esta carpeta.
//
// Úsese en una base de pruebas: deja productos CARGA-xxxx, usuarios cargaNN y ventas de prueba.

import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import os from 'node:os';

const API = process.env.API ?? 'http://localhost:8081';
const ADMIN_USUARIO = process.env.ADMIN_USUARIO ?? 'admin';
const ADMIN_CLAVE = process.env.ADMIN_CLAVE ?? 'admin123';
const PRODUCTOS = Number(process.env.PRODUCTOS ?? 5000);
const USUARIOS = Number(process.env.USUARIOS ?? 20);
const BUSQUEDAS = Number(process.env.BUSQUEDAS ?? 25);
const VENTAS = Number(process.env.VENTAS ?? 10);
const CLAVE_VENDEDOR = 'Carga2026x';
const CARPETA = dirname(fileURLToPath(import.meta.url));

const NOMBRES = ['Martillo', 'Alicate', 'Destornillador', 'Tubo PVC', 'Codo PVC', 'Cable eléctrico', 'Interruptor',
  'Tomacorriente', 'Candado', 'Cerradura', 'Pintura látex', 'Brocha', 'Clavo', 'Tornillo', 'Perno', 'Lija',
  'Cemento', 'Llave de paso', 'Cinta aislante', 'Silicona'];
const DETALLES = ['de acero', 'de 1/2"', 'de 3/4"', 'de 2.5 mm', 'de 4 mm', 'reforzado', 'galvanizado', 'blanco',
  'negro', 'mediano', 'grande', 'pequeño', 'industrial', 'doméstico', 'cromado'];
const TERMINOS = ['martillo', 'pvc', 'cable', 'candado', 'pintura', 'tornillo', 'acero', 'galvanizado', 'llave',
  'cinta', 'CARGA-01', 'CARGA-25', 'silicona', 'perno', 'brocha'];

// ---------- utilidades ----------

async function llamar(metodo, ruta, { token, cuerpo } = {}) {
  const inicio = performance.now();
  let estado = 0;
  let datos = null;
  try {
    const res = await fetch(API + ruta, {
      method: metodo,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: 'Bearer ' + token } : {}),
      },
      body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo),
    });
    estado = res.status;
    const texto = await res.text();
    datos = texto ? JSON.parse(texto) : null;
  } catch (e) {
    datos = { mensaje: String(e.message ?? e) };
  }
  return { estado, datos, ms: performance.now() - inicio };
}

async function exigir(metodo, ruta, opciones, permitidos = [200, 201]) {
  const r = await llamar(metodo, ruta, opciones);
  if (!permitidos.includes(r.estado)) {
    throw new Error(`${metodo} ${ruta} respondió ${r.estado}: ${JSON.stringify(r.datos)}`);
  }
  return r;
}

/** Ejecuta las tareas con a lo más `limite` en paralelo. */
async function enParalelo(tareas, limite) {
  const resultados = new Array(tareas.length);
  let siguiente = 0;
  async function trabajador() {
    while (siguiente < tareas.length) {
      const i = siguiente++;
      resultados[i] = await tareas[i]();
    }
  }
  await Promise.all(Array.from({ length: Math.min(limite, tareas.length) }, trabajador));
  return resultados;
}

function percentil(ordenados, p) {
  if (ordenados.length === 0) return 0;
  const i = Math.min(ordenados.length - 1, Math.ceil((p / 100) * ordenados.length) - 1);
  return ordenados[Math.max(0, i)];
}

function resumir(nombre, mediciones, limiteMs) {
  const ok = mediciones.filter((m) => m.estado >= 200 && m.estado < 300);
  const tiempos = ok.map((m) => m.ms).sort((a, b) => a - b);
  const errores = {};
  for (const m of mediciones.filter((x) => !(x.estado >= 200 && x.estado < 300))) {
    const clave = `${m.estado} ${m.datos?.mensaje ?? ''}`.trim();
    errores[clave] = (errores[clave] ?? 0) + 1;
  }
  const r = {
    nombre,
    peticiones: mediciones.length,
    exitosas: ok.length,
    errores,
    promedioMs: tiempos.length ? tiempos.reduce((a, b) => a + b, 0) / tiempos.length : 0,
    p50Ms: percentil(tiempos, 50),
    p95Ms: percentil(tiempos, 95),
    maxMs: tiempos.at(-1) ?? 0,
    limiteMs,
  };
  r.cumple = limiteMs ? ok.length === mediciones.length && r.p95Ms < limiteMs : undefined;
  return r;
}

const ms = (x) => `${Math.round(x)} ms`;

// ---------- 1. datos de prueba ----------

async function prepararProductos(tokenAdmin) {
  const { datos: existentes } = await exigir('GET', '/api/productos?buscar=', { token: tokenAdmin });
  const faltan = PRODUCTOS - existentes.length;
  if (faltan <= 0) {
    console.log(`Ya hay ${existentes.length} productos; no se cargan más.`);
    return;
  }
  const { datos: categorias } = await exigir('GET', '/api/categorias', { token: tokenAdmin });
  let categoria = categorias.find((c) => c.nombre === 'Prueba de carga');
  if (!categoria) {
    categoria = (await exigir('POST', '/api/categorias', { token: tokenAdmin, cuerpo: { nombre: 'Prueba de carga' } })).datos;
  }
  const yaCargados = existentes.filter((p) => p.codigo.startsWith('CARGA-')).length;
  console.log(`Cargando ${faltan} productos de prueba con stock (puede tardar unos minutos)...`);
  let hechos = 0;
  const tareas = Array.from({ length: faltan }, (_, k) => async () => {
    const n = yaCargados + k + 1;
    const codigo = 'CARGA-' + String(n).padStart(4, '0');
    const descripcion = `${NOMBRES[n % NOMBRES.length]} ${DETALLES[n % DETALLES.length]} ${n}`;
    const compra = 5 + (n % 40);
    const { datos: producto } = await exigir('POST', '/api/productos', {
      token: tokenAdmin,
      cuerpo: {
        codigo, descripcion, categoriaId: categoria.id,
        precioCompra: compra.toFixed(2), precioVenta: (compra * 1.4).toFixed(2), stockMinimo: 5,
      },
    });
    await exigir('POST', '/api/movimientos', {
      token: tokenAdmin,
      cuerpo: {
        productoId: producto.id, tipo: 'ENTRADA', cantidad: 1000, motivo: 'Stock para la prueba de carga',
        tipoDocumento: 'GUIA_REMISION', numeroDocumento: 'T900-' + n, fechaDocumento: new Date().toISOString().slice(0, 10),
        proveedor: 'Proveedor de prueba',
      },
    });
    if (++hechos % 500 === 0) console.log(`  ${hechos} de ${faltan}`);
  });
  await enParalelo(tareas, 8);
}

async function prepararVendedores(tokenAdmin) {
  const tokens = [];
  for (let i = 1; i <= USUARIOS; i++) {
    const usuario = 'carga' + String(i).padStart(2, '0');
    await exigir('POST', '/api/usuarios', {
      token: tokenAdmin,
      cuerpo: { usuario, nombre: 'Vendedor de carga ' + i, clave: CLAVE_VENDEDOR, rol: 'VENDEDOR' },
    }, [201, 409]);
    const { datos } = await exigir('POST', '/api/auth/login', { cuerpo: { usuario, clave: CLAVE_VENDEDOR } });
    await exigir('POST', '/api/caja/abrir', { token: datos.token, cuerpo: { monto: '100.00' } }, [201, 409]);
    tokens.push(datos.token);
  }
  return tokens;
}

// ---------- 2. pruebas ----------

async function pruebaBusqueda(tokens) {
  const mediciones = [];
  await Promise.all(tokens.map(async (token, u) => {
    for (let i = 0; i < BUSQUEDAS; i++) {
      const termino = TERMINOS[(u + i) % TERMINOS.length];
      const r = await llamar('GET', `/api/productos?soloActivos=true&buscar=${encodeURIComponent(termino)}`, { token });
      mediciones.push(r);
    }
  }));
  return mediciones;
}

async function pruebaVentas(tokens, productos) {
  const mediciones = [];
  await Promise.all(tokens.map(async (token, u) => {
    for (let i = 0; i < VENTAS; i++) {
      const lineas = [0, 1, 2].map((k) => ({
        productoId: productos[(u * VENTAS * 3 + i * 3 + k) % productos.length].id,
        cantidad: 1 + ((i + k) % 3),
      }));
      const r = await llamar('POST', '/api/ventas', {
        token,
        cuerpo: { tipoComprobante: 'BOLETA', metodoPago: 'EFECTIVO', lineas },
      });
      mediciones.push(r);
    }
  }));
  return mediciones;
}

async function pruebaUltimaUnidad(tokenAdmin, tokens, producto) {
  await exigir('POST', '/api/movimientos', {
    token: tokenAdmin,
    cuerpo: { productoId: producto.id, tipo: 'AJUSTE', cantidad: 1, motivo: 'Prueba de la última unidad' },
  });
  const intentos = await Promise.all(tokens.map((token) => llamar('POST', '/api/ventas', {
    token,
    cuerpo: { tipoComprobante: 'BOLETA', metodoPago: 'EFECTIVO', lineas: [{ productoId: producto.id, cantidad: 1 }] },
  })));
  const { datos: final } = await exigir('GET', `/api/productos/${producto.id}`, { token: tokenAdmin });
  const exitosas = intentos.filter((r) => r.estado === 201 || r.estado === 200).length;
  const errores = {};
  for (const r of intentos.filter((x) => !(x.estado === 201 || x.estado === 200))) {
    const clave = `${r.estado} ${r.datos?.mensaje ?? ''}`.trim();
    errores[clave] = (errores[clave] ?? 0) + 1;
  }
  return { intentos: intentos.length, exitosas, errores, stockFinal: final.stock, cumple: exitosas === 1 && final.stock === 0 };
}

// ---------- 3. principal ----------

async function main() {
  console.log(`API: ${API}`);
  const { datos: login } = await exigir('POST', '/api/auth/login', { cuerpo: { usuario: ADMIN_USUARIO, clave: ADMIN_CLAVE } });
  const tokenAdmin = login.token;

  await prepararProductos(tokenAdmin);
  const { datos: todos } = await exigir('GET', '/api/productos?buscar=CARGA-&soloActivos=true', { token: tokenAdmin });
  const totalProductos = (await exigir('GET', '/api/productos?buscar=', { token: tokenAdmin })).datos.length;
  const productos = todos.filter((p) => p.stock >= 50);
  if (productos.length < 30) throw new Error('No hay suficientes productos de prueba con stock');
  console.log(`Productos en la base: ${totalProductos}`);

  console.log(`Preparando ${USUARIOS} vendedores con su caja abierta...`);
  const tokens = await prepararVendedores(tokenAdmin);

  // Calentamiento: la primera petición de cada ruta es más lenta mientras la JVM compila el código.
  await pruebaBusqueda(tokens.slice(0, 2));

  console.log(`Búsqueda: ${USUARIOS} usuarios a la vez, ${BUSQUEDAS} búsquedas cada uno...`);
  const busqueda = resumir('Búsqueda de productos (GET /api/productos)', await pruebaBusqueda(tokens), 1000);

  console.log(`Ventas: ${USUARIOS} usuarios a la vez, ${VENTAS} boletas de 3 productos cada uno...`);
  const ventas = resumir('Registro de venta (POST /api/ventas)', await pruebaVentas(tokens, productos), 2000);

  console.log('Última unidad: todos intentan vender la misma unidad a la vez...');
  const ultima = await pruebaUltimaUnidad(tokenAdmin, tokens, productos.at(-1));

  const fecha = new Date();
  const equipo = `${os.cpus()[0]?.model ?? 'CPU'} (${os.cpus().length} núcleos), ${Math.round(os.totalmem() / 2 ** 30)} GB de RAM, ${os.type()}`;
  const resultado = { fecha: fecha.toISOString(), api: API, equipo, productos: totalProductos, usuarios: USUARIOS, busqueda, ventas, ultima };
  writeFileSync(join(CARPETA, 'resultados-prueba-carga.json'), JSON.stringify(resultado, null, 2));

  const fila = (r) => `| ${r.nombre} | ${r.peticiones} | ${r.exitosas} | ${ms(r.promedioMs)} | ${ms(r.p50Ms)} | ${ms(r.p95Ms)} | ${ms(r.maxMs)} | < ${r.limiteMs} ms | ${r.cumple ? 'Cumple' : 'No cumple'} |`;
  const listaErrores = (e) => Object.keys(e).length ? Object.entries(e).map(([k, v]) => `${v} × ${k}`).join('; ') : 'ninguno';
  const md = [
    '# Resultados de la prueba de carga',
    '',
    `- Fecha: ${fecha.toLocaleString('es-PE')}`,
    `- Equipo: ${equipo}`,
    `- API: ${API} con PostgreSQL`,
    `- Productos en la base: ${totalProductos}`,
    `- Usuarios simultáneos: ${USUARIOS}`,
    '',
    '| Operación | Peticiones | Exitosas | Promedio | p50 | p95 | Máximo | Criterio | Resultado |',
    '|---|---|---|---|---|---|---|---|---|',
    fila(busqueda),
    fila(ventas),
    '',
    `Errores en la búsqueda: ${listaErrores(busqueda.errores)}.`,
    `Errores en las ventas: ${listaErrores(ventas.errores)}.`,
    '',
    '## Última unidad (RNF4)',
    '',
    `${ultima.intentos} vendedores intentaron vender a la vez la última unidad de un producto.`,
    `Ventas registradas: ${ultima.exitosas}. Stock final: ${ultima.stockFinal}. Rechazos: ${listaErrores(ultima.errores)}.`,
    `Resultado: ${ultima.cumple ? 'Cumple (una sola venta y stock 0)' : 'No cumple'}.`,
    '',
    'El criterio se evalúa con el percentil 95 (p95): el 95 % de las peticiones respondió en ese tiempo o menos.',
    '',
  ].join('\n');
  writeFileSync(join(CARPETA, 'resultados-prueba-carga.md'), md);
  console.log('\n' + md);
}

main().catch((e) => {
  console.error('La prueba se detuvo:', e.message);
  process.exit(1);
});
