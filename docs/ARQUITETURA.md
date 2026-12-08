# Mi Box Remapper: arquitetura e análise técnica

**Versão 1.0.0** (versionCode 4).

Aplicativo Android TV que remapeia os botões físicos do controle da Xiaomi Mi Box 3 (**Netflix** e
**Prime Video** de fábrica, mais até 8 botões personalizados) para abrir qualquer app instalado.

## 1. Dispositivo analisado

| Item | Valor |
|---|---|
| Caixa | Xiaomi Mi Box 3 (MDZ-16-AB), codinome `once`, modelo `MIBOX3` |
| Android | 9 (API 28), build PI.3934, patch de segurança 2021-07-05 |
| CPU | ARMv7 (armeabi-v7a) |
| SELinux | Enforcing |
| Controle | MINIMEN MM0098 (não original), exposto como `Xiaomi RC` em `/dev/input/event2` |

## 2. O que foi descoberto

Com `getevent -l` e `logcat`:

| Botão | Scancode (MSC_SCAN) | Tecla Linux | Keycode Android | Ação de fábrica |
|---|---|---|---|---|
| Netflix | `0x000c01b8` | `KEY_VIDEO` | 1001 | `PhoneWindowManager` abre `nflx://www.netflix.com/` |
| Prime Video | `0x000c006c` | `KEY_YELLOW` | 191 (`BUTTON_4`) | abre `com.amazon.amazonvideo.livingroom/com.amazon.ignition.IgnitionActivity` |

Trechos do log do firmware:

```
WindowManager: interceptKeyBeforeQueueing it's a netflix key
WindowManager: interceptKeyBeforeQueueing it's a keycode_button4 key to start prime video
```

### Consequências técnicas

1. As duas teclas são tratadas em `interceptKeyBeforeQueueing`, no sistema (uid 1000), **antes** de qualquer
   app, `AccessibilityService` ou `InputMethod`. **Nenhum app comum consegue interceptá-las nem impedir a
   ação original.**
2. O sistema não expõe nenhuma configuração para trocar o destino (nada em `settings`/`getprop`).
3. Mudar o mapeamento "de verdade" exigiria editar o keylayout em `/system` ou `/vendor` (root).
4. O que é possível: **detectar** o evento no nível do kernel (`/dev/input`) e **reagir**.
   O usuário `shell` do ADB está no grupo `input`; um app comum não está.

## 3. Alternativas avaliadas

| Abordagem | Resultado |
|---|---|
| `AccessibilityService` / `dispatchKeyEvent` | Inviável: a tecla é consumida antes. |
| Root / editar keylayout | Não disponível (bootloader/firmware), fora do escopo. |
| Script no PC por ADB (como o `firetv-remapper`) | Funciona, mas depende do PC ligado após cada reinício. |
| **App com cliente ADB embutido** (escolhida) | Funciona sozinho; precisa de uma autorização única. |

O projeto de referência (`firetv-remapper`) usa o mesmo princípio (ler `getevent` e reagir), mas não foi
copiado: scancodes, nome do dispositivo e pacotes são específicos do Fire TV.

## 4. Arquitetura da solução

```
 Controle ──BT/HID──> /dev/input/event2 ("Xiaomi RC")
                           │  (lido como usuário "shell")
                           ▼
   ┌───────────────── app.miboxremapper ─────────────────┐
   │ RemapService (foreground)                           │
   │   └─ RemapEngine                                    │
   │        ├─ dadb ──TCP──> 127.0.0.1:5555 (adbd local) │
   │        ├─ "shell:getevent -l /dev/input/eventN"     │
   │        │    (pty: saída linha a linha)             │
   │        └─ ao detectar o scancode:                   │
   │             am start -n <app escolhido>             │
   │             am force-stop <app original>            │
   │             (confere 3x se o original voltou)       │
   │ BootReceiver ─ inicia o serviço no boot             │
   │ MainActivity / PickerActivity / LearnActivity ─ UI  │
   │ Buttons (SharedPreferences, JSON) ─ N botões        │
   │ Prefs ─ remapeamento ativado                        │
   └─────────────────────────────────────────────────────┘
```

Pontos de projeto:

- **Pty:** o serviço `shell:` do adbd (v1) aloca um pty, então o `getevent` descarrega a saída a cada
  linha. Em pipe simples (`shell,v2,raw`) ele só descarrega ao terminar e perderia o evento.
- **Todos os dispositivos de entrada:** o motor escuta todos os `/dev/input/eventN` (`getevent -l` com
  prefixo do nó), mapeia nó→nome via `getevent -i` e um watchdog (5 s) reinicia a escuta se a lista de nós
  mudar (controle reconectou). Cada botão guarda o scancode e, opcionalmente, o nome do dispositivo.
- **Abre primeiro, fecha depois:** o firmware sempre abre o app original; o motor abre o escolhido e
  encerra o original em seguida. Medido: ~220 ms entre a tecla e o `force-stop`.
- **Debounce:** 1,5 s por botão.
- **Reconexão:** backoff de 2 s até 30 s se o ADB cair.
- **targetSdk 28:** mira exatamente o Android 9 da Mi Box, sem as restrições de visibilidade de pacotes
  (API 30+) e de tipos de serviço em primeiro plano (API 34+).

### Botões, aprendizado de tecla e identidade visual

- **N botões:** `ButtonConfig(id, nome, embutido, código, dispositivo, appOriginal, destino)` guardado em
  JSON (`buttons_v2`, SharedPreferences), com migração das chaves antigas. Máximo de 8. Os embutidos
  (Netflix, Prime Video) não podem ser removidos; os criados pelo usuário podem ser renomeados/removidos.
- **Aprender tecla / Adicionar botão (`LearnActivity`):** o motor registra a próxima tecla que não seja de
  navegação (setas, OK, voltar, início, menu, energia, volume), por até 30 s. Códigos já usados por outro
  botão são recusados. Em seguida consulta `dumpsys activity activities` (até 8×500 ms) para descobrir o app
  de fábrica que o firmware abriu, encerra-o e traz o Remapper de volta; esse app passa a ser o "original"
  encerrado nos próximos acionamentos.
- **Identidade visual:** cores em `res/values/colors.xml` e formas em `res/drawable/` (selectors/shapes),
  derivadas da pasta `design/`. A UI é construída em código com Views nativas (`Ui.kt`). Foco no D-pad:
  anel branco de 3 dp com halo e escala em 120 ms. O banner de TV e o ícone são vetores; o texto do banner
  foi convertido em caminhos a partir da fonte Roboto (sem depender de fonte em tempo de execução).
- **Rodapé:** "Mi Box Remapper v<versionName> © 2026 Daniel Poiares", lendo a versão do `PackageInfo`.

## 5. Permissões e requisitos

- **Depuração USB ativada** nas Opções do desenvolvedor (nesta caixa a porta TCP 5555 volta sozinha após
  reiniciar, verificado).
- **Autorização ADB única:** na primeira conexão a TV mostra "Permitir depuração USB?". Marque
  "Sempre permitir". A chave RSA fica em `filesDir` do app; é preservada em atualizações e perdida se o
  app for desinstalado.
- Permissões do app: `INTERNET` (socket local), `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`.
- Não usa root nem Shizuku.

## 6. Instalação

1. Compile: `.\gradlew.bat assembleRelease` (o release é assinado via `keystore.properties`, fora do versionamento).
2. Instale: `.\scripts\install.ps1 -Ip <IP da Mi Box>` (ou `adb install -r app\build\outputs\apk\debug\app-debug.apk`).
3. Aceite o pedido na TV marcando "Sempre permitir".

## 7. Uso

1. Abra **Mi Box Remapper** (lista de apps da TV).
2. Em cada botão, clique em **Escolher app** e selecione o app (os de Android TV aparecem primeiro).
3. **Restaurar original** devolve o comportamento de fábrica ao botão. **Aprender tecla** associa outra
   tecla do controle ao botão; **Adicionar botão** cria um botão novo (renomear/remover nos criados).
4. O botão superior **ativa/desativa** o remapeamento.
5. Não é preciso deixar o app aberto: o serviço roda em segundo plano e inicia no boot.

## 8. Limitações conhecidas

- **O app original aparece por instantes** (centenas de ms): o firmware o abre antes de qualquer
  possibilidade de reação.
- Os scancodes padrão foram medidos com o controle **MINIMEN MM0098**. O controle original da Xiaomi pode
  enviar scancodes diferentes (não testado); use **Aprender tecla** para capturar o do seu controle.
- Outros modelos de Mi Box não foram testados.
- Depende de o `adbd` aceitar TCP em `127.0.0.1:5555`. Se uma atualização do firmware mudar isso, o
  status mostrará erro de conexão.
- Reinstalar (desinstalar e instalar) apaga a chave ADB e exige nova autorização na TV.
- Fechar o app original usa `force-stop`: ele perde estado não salvo (ex.: o Netflix reinicia).

## 9. Diagnóstico e recuperação

Capturar o evento de um botão (do PC):

```powershell
adb -s <IP>:5555 shell "getevent -l -c 6 /dev/input/event2"
adb -s <IP>:5555 shell "logcat -d -v time | grep -E 'interceptKeyTq|netflix key|prime video'"
```

| Sintoma | Causa provável | Ação |
|---|---|---|
| Status "Conectando…" parado | Diálogo de autorização não aceito | Aceite na TV; se sumiu, reabra o app |
| Erro de conexão | Depuração USB desativada ou porta 5555 fechada | Ative a depuração USB nas Opções do desenvolvedor |
| "aguardando o controle" | Controle sem conexão ou nome diferente | Acorde o controle; confira `getevent -i` |
| Botão não reage | Scancode diferente (outro controle) | Use **Aprender tecla** no botão |
| Quer o padrão de fábrica | — | **Restaurar original** na tela, ou desative o remapeamento |
| Voltar tudo | — | Desinstale o app: `adb uninstall app.miboxremapper` |

Reautorizar o ADB se a permissão for perdida: reabra o app e aceite o diálogo; se ele não aparecer,
em Opções do desenvolvedor use "Revogar autorizações de depuração USB" e abra o app de novo.
