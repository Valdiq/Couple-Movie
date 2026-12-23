// Textos legales en español. The English source is en.js; wording rules are in locales/README.md.
export default {
    privacy: (v) => `
## Quiénes somos

CoupleMovie («nosotros») es una aplicación web que ayuda a parejas y grupos pequeños a elegir películas y series juntos.
La lleva una persona particular, no una empresa, que decide cómo se usan tus datos (en el RGPD, el «responsable del
tratamiento»). Para cualquier cosa sobre tus datos, escribe a ${v.contact}.

## Qué datos recogemos y para qué

**Tu cuenta.** Correo electrónico, nombre de usuario, nombre y apellidos, contraseña (solo guardamos un hash
irreversible), foto de perfil, idioma, plan y fechas de la prueba, y contadores para los límites del plan. Si entras con
Google, también el identificador de tu cuenta de Google, tu nombre, tu correo y la dirección de tu foto. *Para qué:* para
que tu cuenta funcione (contrato, art. 6.1.b del RGPD).

**Lo que haces en la aplicación.** Favoritos, notas y películas vistas, la conexión con tu pareja y la lista de los dos,
los grupos con sus listas e invitaciones, las notas secretas y sus comentarios, las votaciones del grupo, las noches de
cine con su zona horaria y respuestas, las sesiones de swipe en vivo y tus elecciones, las películas que has saltado, el
historial importado de Letterboxd o IMDb, tu país y tus plataformas, la afinidad de gustos y las conversaciones con el
chat de IA. *Para qué:* son las funciones que usas (contrato).

**Lo que ven tu pareja y tu grupo.** Las personas con las que te conectas ven lo que muestra cada función: listas
compartidas, notas ya reveladas, votos, noches de cine y afinidad de gustos. Nunca ven tu contraseña, tu correo ni tus
conversaciones privadas con la IA.

**Personas invitadas.** Quien entra en un swipe en vivo con tu enlace solo indica un nombre para mostrar. Sus elecciones
pertenecen a esa sesión y desaparecen con ella.

**Notificaciones push.** Solo si las permites en el navegador. Guardamos la dirección push y las claves del navegador, tu
idioma y tus ajustes de notificaciones (consentimiento, art. 6.1.a; puedes desactivarlas cuando quieras en la página Perfil).

**Seguridad y prevención de abusos.** Usamos tu dirección IP solo en memoria para limitar el número de peticiones, y
nuestros servidores guardan registros técnicos (hora, ruta, estado, errores). *Para qué:* para que el servicio sea seguro
(interés legítimo, art. 6.1.f).

**Cómo se usa la aplicación.** Cuando usas la aplicación con tu cuenta, anotamos en nuestra propia base de datos qué días la
abres (y si ese día estás conectado con tu pareja), qué límites gratis alcanzas, si miras los precios y qué plan de pago
pides. Para esto no miramos tus conversaciones, listas ni notas. *Para qué:* para saber si la aplicación es útil y qué planes
de pago ofrecer (interés legítimo, art. 6.1.f). Puedes oponerte cuando quieras: escríbenos.

**Interés por los planes de pago.** Si nos lo pides, te escribiremos cuando abran los planes de pago y no usaremos tu correo
para nada más en este contexto (consentimiento, art. 6.1.a; puedes retirarlo en la misma ventana o escribiéndonos). Si nos
cuentas qué te gustaría ver en un plan, leeremos tu respuesta para mejorarlo (interés legítimo).

**Pagos (todavía no disponibles).** Cuando lleguen los planes de pago, Stripe tratará tus datos de pago. Nosotros solo
guardaremos los identificadores de cliente y suscripción de Stripe y tu plan. Nunca vemos el número de tu tarjeta.

No vendemos tus datos, no mostramos anuncios y no usamos herramientas externas de análisis ni de seguimiento.

## Funciones de IA y dónde se ejecutan

El chat de IA y la búsqueda con IA envían tu mensaje y el contexto necesario para responder (por ejemplo, tus listas, tus
notas y los gustos compartidos de tu pareja o grupo) a Google Vertex AI (Gemini) en la **multirregión de la UE**. La
búsqueda con IA también convierte tu consulta en un vector en nuestro propio servidor. Estos datos sirven para responderte
y no los usamos para nada más. Según las condiciones de Google Cloud, Google no entrena sus modelos de IA con ellos
([gobernanza de datos de Vertex AI](https://cloud.google.com/vertex-ai/generative-ai/docs/data-governance)). La IA puede
equivocarse: consulta los Términos del servicio.

## Dónde se guardan tus datos

- Nuestro servidor: Google Cloud Run en **europe-central2 (Varsovia, Polonia)**.
- Nuestra base de datos: **Neon** Postgres, alojada en la **Unión Europea**.
- IA: **Google Vertex AI**, multirregión de la UE.
- La propia web: **Cloudflare Pages**, una red mundial que ve tu dirección IP y los datos de tu navegador al servir la página.

## Quién trata datos por nosotros

- **Google Cloud** (Google Ireland / Google LLC): alojamiento, registros, IA (Vertex AI) y el acceso con Google, si lo usas.
- **Neon, Inc.**: alojamiento de la base de datos.
- **Cloudflare, Inc.**: alojamiento y entrega de la web.
- **Envío de correos**: **Google** (Gmail SMTP) envía los correos de registro, cambio de contraseña e invitación.
- **Servicios push de los navegadores** (Google, Mozilla, Apple o Microsoft, según tu navegador): entregan notificaciones cifradas.
- **Stripe** (más adelante, cuando haya pagos): pagos y facturas.

Los datos de las películas vienen de **TMDB** (los de streaming, de **JustWatch** a través de TMDB) y de **OMDb**. Les
enviamos identificadores de películas y, en algunas búsquedas, el texto buscado, pero nunca los datos de tu cuenta.

Estas empresas tratan tus datos según sus condiciones de tratamiento de datos. Algunas están en Estados Unidos. Cuando los
datos salen de la UE, la transferencia se basa en el Marco de Privacidad de Datos UE-EE. UU. (Data Privacy Framework) o en
las cláusulas contractuales tipo de la UE.

## Cuánto tiempo los guardamos

- Tu cuenta y los datos de la aplicación: hasta que elimines la cuenta. La eliminación es inmediata.
- Vista previa del historial importado: 24 horas. Películas saltadas: 180 días.
- Datos de uso: 180 días. Los planes que pediste y tus respuestas: hasta que elimines la cuenta.
- Sesiones de swipe en vivo: 30 días después de terminar. Acceso de invitado: 24 horas. Enlaces de invitación: 7 días.
- Enlaces para entrar y cambiar la contraseña: hasta que caduquen.
- Registros del servidor: 30 días (plazo predeterminado de Google Cloud Logging).
- Copias de seguridad: los datos eliminados pueden seguir en las copias hasta 30 días y después desaparecen del todo.
- Datos de pago (más adelante): el tiempo que exija la ley fiscal.

## Tus derechos

El RGPD te permite acceder a tus datos, corregirlos, exportarlos y eliminarlos, limitar su uso u oponerte a él, y retirar
tu consentimiento cuando quieras. Dos cosas puedes hacerlas por tu cuenta en la página **Perfil**, en **Tus datos**:

- **Descargar mis datos**: un archivo JSON con todo lo que guardamos sobre tu cuenta.
- **Eliminar mi cuenta**: elimina al momento tu cuenta y sus datos. Si organizas un grupo, se cierra; la conexión con tu
  pareja se rompe y con ella desaparecen la lista de los dos, las noches de cine y las notas secretas.

Para todo lo demás, escribe a ${v.contact}. Respondemos en un mes como máximo. También puedes reclamar ante la autoridad
de protección de datos del país de la UE donde vives, trabajas o crees que ocurrió el problema
([lista de autoridades](https://www.edpb.europa.eu/about-edpb/about-edpb/members_en)).

## Menores

CoupleMovie no es para menores de 16 años, en ningún país. Si crees que un menor tiene una cuenta, escríbenos y la
eliminaremos.

## Cambios

Si cambia la forma en que usamos los datos, actualizaremos esta página y te avisaremos en la aplicación de los cambios
importantes.
`,
    terms: (v) => `
## El servicio

CoupleMovie ayuda a parejas y grupos a elegir películas y series juntos. Lo lleva una persona particular, no una empresa.
Al crear una cuenta aceptas estos términos y la Política de privacidad.

## Tu cuenta

Debes tener al menos 16 años. Protege tu contraseña: respondes de lo que ocurra en tu cuenta. Una cuenta por persona.
Puedes eliminarla cuando quieras en la página Perfil.

## Planes y precios

Los precios están en dólares estadounidenses. Antes de pagar verás el precio completo, con los impuestos o el IVA que te correspondan.

- **Gratis**: sin coste, con los límites diarios y semanales que se indican en la página Planes.
- **Solo**: ${v.price.soloMonth} al mes o ${v.price.soloYear} al año.
- **Duo**: ${v.price.duoMonth} al mes o ${v.price.duoYear} al año. Paga una de las dos personas, y Duo vale para ambas y
  para vuestro espacio común mientras sigáis conectados.
- **Grupo**: ${v.price.group} al mes para un máximo de ${v.includedSlots} personas (incluida la que organiza), más
  ${v.price.extraSlot} al mes por cada persona adicional, hasta ${v.maxSlots}. Paga quien organiza el grupo, y todos sus
  miembros tienen las funciones de grupo mientras formen parte de él.

Los límites de cada plan están en la página Planes y pueden cambiar. Si un cambio reduce un plan de pago, te avisaremos antes.

**Los pagos todavía no están disponibles.** Por ahora solo existen el plan gratis, la prueba de Duo y la activación
gratis que se explica abajo. Elegir un plan en la página Planes solo nos dice que te interesa: no es un pedido.

## Prueba gratis

Duo es gratis durante ${v.trialDays} días y sin tarjeta. Cada cuenta puede usar la prueba **una sola vez**. Al terminar
vuelves automáticamente a tu plan anterior y no se te cobra nada.

Mientras los pagos no estén disponibles, también puedes activar gratis **un** plan de pago a tu elección durante
${v.unlockDays} días, una vez por cuenta y sin tarjeta. Se desactiva solo y no se te cobra nada.

## Renovación y cancelación

Los planes de pago se renuevan solos cada mes o cada año hasta que los canceles. Puedes hacerlo cuando quieras en la página
Perfil. El plan sigue activo hasta el final del periodo pagado y no se devuelve la parte no usada, salvo que la ley lo
exija. Si eliminas tu cuenta, cualquier suscripción se cancela al momento.

Si vives en la UE, puedes desistir de una compra en 14 días sin dar ningún motivo: escribe a ${v.contact}. Al pagar te
preguntaremos si el plan debe empezar de inmediato. Si aceptas y luego desistes dentro de esos 14 días, te devolveremos el
precio menos la parte de los días en que ya tuviste el plan.

## Funciones de IA

El chat de IA, la búsqueda con IA, las sugerencias de «Sorpréndeme» y algunas traducciones los hace una IA. Pueden contener
errores, estar anticuados o no ser de tu gusto, y no son consejo profesional. Comprueba por tu cuenta lo importante, como
la edad recomendada o dónde se puede ver una película. No escribas información personal delicada en el chat.

## Uso aceptable

No está permitido: incumplir la ley; acosar a nadie ni hacerse pasar por otra persona; publicar contenido de odio, sexual o
violento en nombres, notas o chats; intentar saltarse los límites del plan, los límites de peticiones o la seguridad;
extraer de forma masiva datos de la aplicación o de las películas; sobrecargar el servicio; ni usar la IA para crear
contenido con otros fines. Podemos suspender o cerrar las cuentas que lo hagan.

## Parejas, grupos e invitaciones

Tú decides con quién te conectas y a quién invitas. Lo que compartes en una pareja o un grupo (listas, notas reveladas,
votos, noches de cine) lo ven sus miembros. Con un enlace de invitación, cualquiera puede entrar en ese swipe en vivo con un
nombre para mostrar hasta que el enlace caduque o lo anules, así que compártelo solo con gente de confianza.

## Datos de las películas

La información de las películas, los carteles, las traducciones y la disponibilidad en streaming vienen de TMDB, JustWatch
(a través de TMDB) y OMDb. No garantizamos que sean completos o correctos, ni que una película esté disponible donde se
indica. Consulta los Créditos más abajo.

## Nuestra responsabilidad

Trabajamos para que CoupleMovie funcione y tus datos estén seguros, pero el servicio se ofrece tal como es, sin garantía de
que esté siempre disponible o libre de errores. Hasta donde permite la ley, no respondemos de daños indirectos, y nuestra
responsabilidad total contigo se limita a lo que nos hayas pagado en los últimos 12 meses. Estos límites no se aplican a los
daños causados a propósito o por negligencia grave, a lesiones o muerte, ni cuando la ley no los permita. Nada de esto
limita tus derechos como consumidor.

## Cambios y fin del servicio

Podemos cambiar estos términos; te avisaremos en la aplicación antes de que se apliquen los cambios importantes. Puedes
dejar de usar CoupleMovie y eliminar tu cuenta cuando quieras.

## Ley y contacto

A estos términos se aplica la ley del país donde vives, y puedes acudir a los tribunales de allí. Antes escríbenos, por
favor, para intentar resolverlo juntos: ${v.contact}.

Estos términos y la Política de privacidad están disponibles en inglés, polaco, ucraniano, español y francés. Si las
versiones no coinciden, vale la inglesa, salvo que la ley del país donde vives diga otra cosa.

## Créditos

**This product uses the TMDB API but is not endorsed or certified by TMDB.** Es decir, CoupleMovie usa la API de TMDB, pero
TMDB no lo avala ni lo certifica. Las películas populares, los títulos y argumentos traducidos, los datos de las series y las
plataformas de streaming vienen de [The Movie Database (TMDB)](https://www.themoviedb.org/).

**Datos de streaming proporcionados por [JustWatch](https://www.justwatch.com/)**, a través de TMDB.

Los detalles de las películas (argumento, reparto, duración, carteles, nota de IMDb) vienen de la
[OMDb API](https://www.omdbapi.com/), con licencia [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). IMDb es
una marca de IMDb.com, Inc.; CoupleMovie no está afiliado a IMDb.
`,
    storage: () => `
## Sin cookies de seguimiento

CoupleMovie **no usa cookies** propias ni herramientas externas de análisis, publicidad o seguimiento. Por eso no hay aviso de
cookies: todo lo que se describe aquí es estrictamente necesario para las funciones que usas.

Cloudflare, que entrega la web, puede guardar una cookie de seguridad de corta duración (como \`__cf_bm\`, hasta 30 minutos)
para distinguir a las personas de los bots. No sirve para seguirte
([cookies de Cloudflare](https://developers.cloudflare.com/fundamentals/reference/policies-compliances/cloudflare-cookies/)).

## Qué guarda tu navegador

**Almacenamiento local** (hasta que cierres sesión o lo borres):

- \`jwt\`: mantiene tu sesión abierta. Se borra al cerrar sesión.
- \`lang\`: el idioma que has elegido.
- \`cm_guest_invite\`: un acceso de invitado pendiente mientras entras en un swipe en vivo desde un enlace.
- \`cm_install_dismissed\`: que has cerrado la tarjeta «instalar la aplicación».

**Almacenamiento de sesión** (desaparece al cerrar la pestaña): \`couple_movie_chat_*\`, el chat de IA que ves en pantalla.

**Caché del service worker**: los archivos de la propia aplicación, para que se abra sin conexión. No contiene datos personales.

**Suscripción push**: solo si permites las notificaciones. Se gestiona en el navegador y en la página Perfil.

Puedes borrar todo esto cuando quieras en los ajustes del navegador. Después tendrás que volver a iniciar sesión.
`,
};
