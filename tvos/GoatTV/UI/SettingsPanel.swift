import GoatCore
import SwiftUI

/// As Definições, com as mesmas páginas do GoatTV Android, num painel à esquerda; no tema "ao lado da imagem" ([aside]), com as linhas da lista de canais
/// dele. Ficam na conta: valem para todas as TVs.
struct SettingsPanel: View {
    @Environment(AppModel.self) private var model

    enum Page: Hashable {
        case root
        case current
        case audio
        case subtitles
        /// A qualidade do HLS a dar: Automático ou uma fixa até mudar de canal (só com mais de uma).
        case hlsQuality
        /// A ligação do canal a dar: o veredicto, os números e o que experimentar (como no Android).
        case connection
        /// "Testar esta lista": a lista e o guia da lista [id] respondem?
        case listTest(String)
        case general
        case playback
        /// A imagem: proporção, barras, desentrelaçar, frame rate, HDR e os ajustes (como no Android).
        case picture
        /// As definições da ligação: buffer, religar, failovers e as avançadas.
        case connectionSettings
        /// A lista de canais: ao abrir, ordem, favoritos, números e logótipos.
        case channelSettings
        case zapping
        case appearance
        /// O tema dos painéis: Vidro (o original) ou Sombra, e no Sombra o seletor branco.
        case theme
        /// Os botões laterais da coluna dos grupos (como no Android): a lista e "Juntar botão".
        case sideButtons
        /// Um botão lateral: mudar, mover para cima/baixo ou tirar.
        case sideButtonOptions(Int)
        /// A ação do botão (o índice), ou de um novo (nil).
        case sideButtonPick(Int?)
        /// "Abrir uma lista": qual.
        case sideButtonPlaylist(Int?)
        /// "Abrir um grupo": qual (da lista aberta).
        case sideButtonGroup(Int?)
        case guide
        case settingsGate
        case parentalGate
        case signOutGate
        case parental
        case newPin
        case lockedGroups
        case lockedChannels
        case lists
        /// Modo TV Pro: desligado ou a tabela de um país.
        case proLineup
        case playlist(String)
        case groups
        case channelGroups
        case channels(String)
        case account
        case licenses
        /// O diário do player neste aparelho (Journal), para ler.
        case playbackHistory
        case topShelf
        /// Escolher o valor de uma definição (a chave JSON).
        case pick(String)
        case userAgent
        case extraEpg(String)
        /// O nome do canal a ver (vazio volta ao da lista).
        case channelName
        /// As várias listas de favoritos: ligar, as listas e juntar uma.
        case favoriteLists
        /// Uma lista de favoritos: mudar o nome ou apagar.
        case favoriteListOptions(String)
        /// O nome de uma lista de favoritos.
        case favoriteListName(String)
        /// A lista de reserva de uma lista (nenhuma, ou outra das listas).
        case backupPlaylist(String)
        /// Automático ou manual (só os canais escolhidos à mão), por lista.
        case backupMode(String)
        /// Os canais da lista na reserva (ver BackupChannelsList) e a escolha de um deles (lista, chave do canal).
        case backupChannels(String)
        case backupChannelPick(String, String)
        /// Escolher o guia (ou, com logo, o logótipo) de um canal: sugestões e pesquisa pelo nome.
        case epgPick(String, Bool, String)
        /// Os canais de guia de um país (os da pesquisa, ou todos com nil).
        case epgCountry(String, Bool, String, String, [EpgGuideChannel]?)
        case epgSearchOther(String, Bool)
        case logoSource
        case epgCountries
        case groupsOrder
        /// O filtro de países da lista em uso.
        case groupCountries
        case channelsOrder(String)
        /// Lista nova, primeiro passo: Xtream Codes ou lista M3U.
        case newPlaylistType
        /// Criar (nil) ou editar uma lista.
        case playlistEdit(String?)
        /// Escrever um campo do formulário da lista.
        case formField(String)
        /// Enviar um relatório: o que aconteceu (opcional).
        case report
    }

    /// O que veio do servidor do guia para a página aberta.
    enum Remote {
        case pick(AppModel.EpgResult<[EpgGuideChannel]>, AppModel.EpgResult<[EpgCountryResult]>)
        case countries(AppModel.EpgResult<[EpgCountryInfo]>)
        case country(AppModel.EpgResult<EpgCountryResult>)
    }

    /// Uma linha de uma página (como o `Item` do Android).
    enum Item: Identifiable {
        case nav(String, String, value: String? = nil, subtitle: String? = nil, to: Page)
        case toggle(String, String, Bool, subtitle: String? = nil, (Bool) -> Void)
        /// Mostrar/esconder: olho (visível) ou olho riscado e esbatido (escondido); OK troca.
        case eye(String, String, Bool, (Bool) -> Void)
        case check(String, String, Bool, subtitle: String? = nil, swatch: AnyShapeStyle? = nil, () -> Void)
        /// Uma escolha com o logótipo à esquerda.
        case logoCheck(String, String, Bool, subtitle: String?, logo: String?, () -> Void)
        case action(String, String, subtitle: String? = nil, () -> Void)
        case info(String, String, String)
        case header(String, String)
        /// O veredicto da ligação no topo da página Ligação (não tem foco).
        case netCard(String)
        /// Um número com a explicação por baixo; [warn] pinta-o de âmbar.
        case stat(String, String, String, subtitle: String?, icon: String, warn: Bool)

        var id: String {
            switch self {
            case .nav(let id, _, _, _, _), .toggle(let id, _, _, _, _), .eye(let id, _, _, _), .check(let id, _, _, _, _, _),
                 .logoCheck(let id, _, _, _, _, _), .action(let id, _, _, _), .info(let id, _, _), .header(let id, _), .netCard(let id), .stat(let id, _, _, _, _, _):
                return id
            }
        }

        var focusable: Bool {
            if case .header = self { return false }
            if case .netCard = self { return false }
            return true
        }
    }

    let start: Page
    /// No tema "ao lado da imagem": as linhas em preto, ao pé da imagem do canal.
    let aside: Bool
    let onClose: () -> Void
    @Environment(\.panelActivity) private var onActivity
    @Environment(\.panelLook) private var panelLook

    init(start: Page, aside: Bool = false, onClose: @escaping () -> Void) {
        self.start = start
        self.aside = aside
        self.onClose = onClose
    }

    @State private var stack: [Page] = []
    @State private var listProbe = ListProbe()
    /// A linha que abriu cada página, para o foco voltar a ela ao recuar.
    @State private var openedFrom: [String] = []
    @State private var pendingFocus: String?
    @State private var confirm: String?
    @State private var text = ""
    @State private var remote: Remote?
    /// O formulário da lista a criar ou editar (fica enquanto o painel está aberto).
    @State private var form = PlaylistForm()
    @State private var saving = false
    /// Na página de reordenar: o item "na mão" (↑/↓ movem-no).
    @State private var moving: String?
    /// A linha em que se está (não refaz nada).
    @State private var reached = Reached()
    @FocusState private var focus: String?

    private final class Reached { var id: String? }

    private var page: Page { stack.last ?? start }
    private var s: Strings { model.strings }

    var body: some View {
        ZStack(alignment: .topLeading) { if aside { besidePage } else { panel } }
        .onAppear {
            guard stack.isEmpty else { return }
            // O PIN das Definições vem primeiro, também para adicionar uma lista a partir do player.
            stack = [(start == .root || start == .newPlaylistType) && model.settingsNeedPin ? .settingsGate : start]
            // Modo TV Pro: os países sem tabela saem das listas em cache (ver AppModel.proLineupChoices).
            model.scanProCountries()
        }
        .onExitCommand { back() }
        .onChange(of: focus) { _, now in
            if let now { reached.id = now }
            onActivity(now == "field")
        }
        .onChange(of: stack) { _, _ in onActivity(focus == "field") }
        .onChange(of: text) { _, _ in onActivity(focus == "field") }
        .task(id: stack) {
            confirm = nil
            moving = nil
            remote = nil
            try? await Task.sleep(for: .milliseconds(60))
            if !wheels { focus = pendingFocus ?? firstFocus }
            pendingFocus = nil
            // A página de uma lista com reserva conta, por trás, os canais que a reserva tem.
            if case .playlist(let id) = page { model.checkBackupCoverage(id) }
            if case .backupChannels(let id) = page { model.checkBackupCoverage(id) }
            await loadRemote(page)
            if !wheels, focus == nil || focus == "loading" { focus = firstFocus }
        }
        // O tema mudou aqui: fica-se na mesma página e na mesma linha.
        .onChange(of: aside) { stay() }
        .onChange(of: panelLook) { stay() }
    }

    /// Com outro tema as linhas são outras vistas, e o sistema dava o foco à primeira (o OK seguinte escolhia o Vidro): volta-se à que o tinha.
    private func stay() {
        guard !aside, let id = reached.id else { return }
        Task { @MainActor in
            var there = 0
            for _ in 0..<8 {
                try? await Task.sleep(for: .milliseconds(60))
                if focus == id { there += 1 } else { (focus, there) = (id, 0) }
                if there > 1 { return }
            }
        }
    }

    private var panel: some View {
        VStack(alignment: .leading, spacing: 14) {
            heading
            content
                .frame(maxHeight: .infinity, alignment: .top)
            Text("GoatTV \(model.appVersion)")
                .font(.goat(size: 20, weight: .semibold))
                .foregroundStyle(Theme.textFaint)
                .padding(.horizontal, 24)
        }
        .padding(.vertical, 28)
        .padding(.horizontal, 16)
        .frame(width: model.panelPoints(model.prefs.panelWidth + 40))
        .frame(maxHeight: .infinity, alignment: .top)
        .panelBackground()
        .focusSection()
    }

    private var heading: some View {
        VStack(alignment: .leading, spacing: 2) {
            // Nas subpáginas, de onde se veio ("‹ Definições") por cima do título.
            if stack.count > 1 {
                HStack(spacing: 8) {
                    Image(systemName: "chevron.left").font(.system(size: 20 * Fonts.scale, weight: .semibold))
                    Text(title(stack[stack.count - 2])).lineLimit(1)
                }
                .font(.goat(size: 24 * Fonts.scale, weight: .semibold))
                .foregroundStyle(Theme.textFaint)
            }
            Text(title(page))
                .font(Fonts.panelTitle)
                .lineLimit(1)
        }
        .padding(.horizontal, 24)
        .padding(.bottom, 6)
    }

    // MARK: Navegação

    /// Enviar um relatório, com o estado do último envio por baixo.
    private var reportItem: Item {
        let status: String
        switch model.report {
        case .idle: status = s.r("send_report_sub")
        case .sending: status = s.r("report_sending")
        case .sent(let id): status = s.r("report_sent", id)
        case .failed(let why): status = why
        }
        return .action("report", s.r("send_report"), subtitle: status) {
            if model.report != .sending { push(.report, from: "report") }
        }
    }

    private func push(_ next: Page, from row: String) {
        if case .playlistEdit(let id?) = next, let p = model.playlists.first(where: { $0.id == id }) { form = PlaylistForm(p) }
        openedFrom.append(row)
        stack.append(next)
    }

    private func back() {
        if stack.count > 1 {
            stack.removeLast()
            pendingFocus = openedFrom.popLast()
        } else {
            onClose()
        }
    }

    /// Volta à lista dos botões laterais (depois de escolher, mover ou tirar um).
    private func popToSideButtons() {
        guard let i = stack.lastIndex(of: .sideButtons) else {
            back()
            return
        }
        pendingFocus = openedFrom.count > i ? openedFrom[i] : nil
        stack = Array(stack.prefix(i + 1))
        openedFrom = Array(openedFrom.prefix(i))
    }

    /// Volta à página "Canal atual" (depois de escolher o guia ou o logótipo); se não houver, fecha.
    private func popToCurrent() {
        guard let i = stack.lastIndex(of: .current) else {
            onClose()
            return
        }
        pendingFocus = openedFrom.count > i ? openedFrom[i] : nil
        stack = Array(stack.prefix(i + 1))
        openedFrom = Array(openedFrom.prefix(i))
    }

    private func loadRemote(_ p: Page) async {
        switch p {
        case .epgPick(let key, _, let query):
            guard let ch = model.content?.byKey[key] else { return }
            let suggest = await model.epgSuggest(ch)
            let search = await model.epgSearch(query)
            if page == p { remote = .pick(suggest, search) }
        case .logoSource:
            guard model.hasAccount else { return }
            let r = await model.epgCountries()
            if page == p { remote = .countries(r) }
        case .epgCountries:
            let r = await model.epgCountries()
            if page == p { remote = .countries(r) }
        case .epgCountry(_, _, let country, _, nil):
            let r = await model.epgCountryChannels(country)
            if page == p { remote = .country(r) }
        default:
            break
        }
    }

    private func replace(_ next: Page) {
        if stack.isEmpty { stack = [next] } else { stack[stack.count - 1] = next }
    }

    private var firstFocus: String? {
        switch page {
        case .groupsOrder: return model.allGroups.first.map { "o:" + $0.id }
        case .channelsOrder(let g): return model.groupChannels(g, includeHidden: true).first.map { "o:" + $0.key }
        case .epgSearchOther, .formField, .report: return "field"
        default: break
        }
        let list = items(page)
        var picking = false
        switch page {
        case .pick, .backupPlaylist, .backupMode: picking = true
        default: break
        }
        if picking, let checked = list.first(where: { if case .check(_, _, true, _, _, _) = $0 { return true } else { return false } }) {
            return checked.id
        }
        return list.first(where: \.focusable)?.id
    }

    // MARK: Conteúdo

    @ViewBuilder
    private var content: some View {
        switch page {
        case .settingsGate:
            PinPad(title: s.t("Enter the PIN", "Escreve o PIN"), subtitle: s.t("Settings are protected", "As Definições estão protegidas")) { pin in
                guard model.unlockSettings(pin) else { return false }
                replace(.root)
                return true
            }
        case .parentalGate:
            PinPad(title: s.t("Enter the PIN", "Escreve o PIN")) { pin in
                guard model.checkPin(pin) else { return false }
                replace(.parental)
                return true
            }
        case .signOutGate:
            PinPad(title: s.t("Enter the PIN", "Escreve o PIN"), subtitle: s.t("Sign out of this TV", "Terminar sessão nesta TV")) { pin in
                guard model.checkPin(pin) else { return false }
                model.signOut()
                return true
            }
        case .newPin:
            PinPad(title: s.t("New PIN", "PIN novo"), subtitle: s.t("4 digits", "4 algarismos")) { pin in
                model.setPin(pin)
                model.showToast(s.t("PIN saved", "PIN guardado"))
                back()
                return true
            }
        case .userAgent:
            textPage(
                placeholder: s.t("Default", "Predefinido"),
                hint: s.t("For providers that block the default one. Empty resets it.", "Para fornecedores que bloqueiam o predefinido. Vazio repõe."),
                initial: model.prefs.userAgent
            ) { value in
                let v = value.trimmingCharacters(in: .whitespacesAndNewlines)
                model.setPref("user_agent", v.isEmpty ? nil : .string(v))
            }
        case .epgSearchOther(let key, let logo):
            textPage(placeholder: model.content?.byKey[key]?.name ?? "", hint: s.t("The name to look for in the guide", "O nome a procurar no guia"),
                     initial: "") { value in
                let q = value.trimmingCharacters(in: .whitespaces)
                guard !q.isEmpty, stack.count >= 2 else { return }
                stack[stack.count - 2] = .epgPick(key, logo, q)
            }
        case .formField(let key):
            textPage(placeholder: key == "server" ? (form.type == .stalker ? "http://…" : s.r("server_hint")) : (key == "url" || key == "epg" ? "http://…" : ""),
                     hint: "", initial: fieldValue(key), secure: key == "pass") { value in
                setField(key, value)
            }
        case .report:
            textPage(placeholder: s.r("report_what"), hint: s.r("send_report_sub"), initial: "", action: s.r("report_send")) { value in
                model.sendReport(value)
            }
        case .groupsOrder:
            orderList(model.allGroups.map { ($0.id, $0.name) }) { id, delta in model.moveGroup(id, delta) }
        case .channelsOrder(let g):
            orderList(model.groupChannels(g, includeHidden: true).map { ($0.key, $0.name) }) { key, delta in model.moveChannel(g, key, delta) }
        case .backupChannels(let id):
            BackupChannelsList(playlistId: id) { channel in push(.backupChannelPick(id, channel.key), from: "bc:" + channel.key) }
        case .backupChannelPick(let id, let key):
            if let channel = model.backupReview(id)?.main.byKey[key] {
                BackupChannelPanel(channel: channel, mainId: id)
            }
        case .favoriteListName(let id):
            if let list = model.favoriteLists.first(where: { $0.id == id }) {
                textPage(placeholder: list.name, hint: "", initial: list.name) { value in
                    model.renameFavoriteList(id, to: value)
                }
            }
        case .channelName:
            if let channel = model.current {
                textPage(placeholder: channel.name, hint: s.r("channel_name_sub"), initial: model.channelNameChoice(channel) ?? "") { value in
                    model.setChannelName(channel, value)
                }
            }
        case .extraEpg(let id):
            textPage(
                placeholder: "https://…/guide.xml.gz",
                hint: s.t("An XMLTV guide for the channels this playlist's guide doesn't have.", "Um guia XMLTV para os canais que o guia da lista não tem."),
                initial: model.prefs.extraEpg[id] ?? ""
            ) { value in
                model.setExtraEpg(id, value.isEmpty ? nil : value)
            }
        default:
            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 4) {
                    // As linhas de cada secção (entre títulos) ficam num bloco, com um traço fino entre elas.
                    ForEach(sections(items(page)), id: \.id) { section in
                        if let header = section.header {
                            row(header).accessibilityIdentifier(header.id)
                        }
                        VStack(spacing: 0) {
                            ForEach(Array(section.rows.enumerated()), id: \.element.id) { index, item in
                                row(item)
                                    .accessibilityIdentifier(item.id)
                                    .overlay(alignment: .top) {
                                        if index > 0, cards {
                                            Rectangle()
                                                .fill(Color.white.opacity(0.07))
                                                .frame(height: 1)
                                                .padding(.leading, leadingInset(item))
                                                .padding(.trailing, 24)
                                        }
                                    }
                            }
                        }
                        // No tema Sombra não há blocos: as linhas ficam soltas sobre a sombra, como a lista de canais.
                        .background(RoundedRectangle(cornerRadius: Corners.side.row, style: .continuous).fill(Color.white.opacity(cards ? 0.04 : 0)))
                    }
                }
                .slidingHighlight(outline: outline)
                .padding(.top, 8)
                .padding(.bottom, 56)
                .padding(.horizontal, 8)
            }
            // Cada página tem a sua lista: sem isto o SwiftUI reaproveitava a mesma ScrollView e uma página curta (ex.: as
            // três opções do AFR) abria com o deslocamento da anterior, com a primeira linha (a escolhida, com o foco)
            // escondida em cima.
            .id(page)
            // A lista desvanece em baixo (há mais para ver).
            .mask(LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.9),
                                         .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
        }
    }

    private struct Section {
        let id: String
        let header: Item?
        let rows: [Item]
    }

    private func sections(_ list: [Item]) -> [Section] {
        var out: [Section] = []
        var header: Item?
        var rows: [Item] = []
        func flush() {
            if header != nil || !rows.isEmpty { out.append(Section(id: header?.id ?? "s\(out.count)", header: header, rows: rows)) }
        }
        for item in list {
            if case .header = item {
                flush()
                header = item
                rows = []
            } else {
                rows.append(item)
            }
        }
        flush()
        return out
    }

    private var outline: AnyShapeStyle { Theme.outline(model.prefs.outlineColor, accent: model.prefs.accent) }

    /// Ícone das páginas na página principal.
    private func icon(_ id: String) -> String? {
        guard page == .root else { return nil }
        switch id {
        case "update": return "arrow.down.circle.fill"
        case "playback": return "play.circle"
        case "picture": return "aspectratio"
        case "connection": return "wifi"
        case "channels": return "list.number"
        case "zapping": return "arrow.up.arrow.down"
        case "guide": return "calendar"
        case "appearance": return "paintpalette"
        case "general": return "slider.horizontal.3"
        case "lists": return "list.bullet"
        case "parental": return "lock"
        case "account": return "person.crop.circle"
        default: return nil
        }
    }

    /// À esquerda da linha: o logótipo do canal a ver, ou o ícone da página num quadrado (a atualização na cor de destaque).
    @ViewBuilder
    private func leading(_ id: String) -> some View {
        if page == .root, id == "current", let channel = model.current {
            ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 80, height: 50))
        } else if let icon = icon(id) {
            // No tema Sombra só o ícone (sem quadrado), na cor da linha (escura na linha branca do seletor branco).
            Image(systemName: icon)
                .font(.system(size: 28, weight: .semibold))
                .foregroundStyle(id == "update" ? AnyShapeStyle(Color.white) : cards ? AnyShapeStyle(Theme.text.opacity(0.85)) : AnyShapeStyle(.primary))
                .frame(width: 60, height: 60)
                .background(
                    RoundedRectangle(cornerRadius: Corners.side.card, style: .continuous)
                        .fill(id == "update" ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Color.white.opacity(cards ? 0.08 : 0)))
                )
        }
    }

    /// As secções em blocos (só no tema Vidro).
    private var cards: Bool { panelLook == Prefs.PanelLook.glass }

    private func leadingInset(_ item: Item) -> CGFloat {
        if page == .root, item.id == "current" { return 126 }
        return icon(item.id) == nil ? 24 : 106
    }

    /// Reordenar: OK pega/larga um item; com ele "na mão", ↑/↓ movem-no (os outros ficam sem foco).
    private func orderList(_ list: [(String, String)], move: @escaping (String, Int) -> Void) -> some View {
        ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(list, id: \.0) { id, name in
                        let isMoving = moving == id
                        Button { moving = isMoving ? nil : id } label: {
                            RowContent(title: name) {
                                Text(isMoving ? s.t("Moving", "A mover") : "↕")
                                    .font(Fonts.rowValue)
                                    .foregroundStyle(isMoving ? AnyShapeStyle(Theme.sky) : AnyShapeStyle(Color.secondary))
                            }
                        }
                        .buttonStyle(FillRowStyle(selected: isMoving, sliding: true))
                        .focused($focus, equals: "o:" + id)
                        .disabled(moving != nil && !isMoving)
                        .id(id)
                    }
                }
                .slidingHighlight(outline: outline)
                .padding(.vertical, 8)
                .padding(.horizontal, 8)
            }
            .onMoveCommand { direction in
                guard let id = moving else { return }
                if direction == .up { move(id, -1) }
                if direction == .down { move(id, 1) }
                proxy.scrollTo(id, anchor: .center)
            }
            .onAppear { if focus == nil, let first = list.first { focus = "o:" + first.0 } }
        }
    }

    private func textPage(placeholder: String, hint: String, initial: String, secure: Bool = false, action: String? = nil,
                          save: @escaping (String) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 20) {
            Group {
                if secure {
                    SecureField(placeholder, text: $text)
                } else {
                    TextField(placeholder, text: $text)
                }
            }
                .font(Fonts.rowTitle)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .focused($focus, equals: "field")
                .onSubmit {
                    save(text)
                    back()
                }
            Text(hint).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim)
            Button {
                save(text)
                back()
            } label: {
                RowContent(title: action ?? s.t("Save", "Guardar"))
            }
            .buttonStyle(FillRowStyle())
            .focused($focus, equals: "save")
        }
        .padding(.horizontal, 8)
        .onAppear { text = initial }
    }

    @ViewBuilder
    private func row(_ item: Item) -> some View {
        switch item {
        case .header(_, let text):
            Text(text.capitals)
                .font(Fonts.section)
                .foregroundStyle(Theme.textFaint)
                .padding(.horizontal, 24)
                .padding(.top, 18)
                .padding(.bottom, 4)
        case .nav(let id, let title, let value, let subtitle, let next):
            Button { push(next, from: id) } label: {
                HStack(spacing: 22) {
                    leading(id)
                    RowContent(title: title, subtitle: subtitle) {
                        if let value, !value.isEmpty {
                            Text(value).font(Fonts.rowValue).opacity(0.82).lineLimit(1)
                        }
                        Image(systemName: "chevron.right").font(.system(size: 22, weight: .semibold)).opacity(0.6)
                    }
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .toggle(let id, let title, let on, let subtitle, let change):
            Button { change(!on) } label: {
                RowContent(title: title, subtitle: subtitle) { SwitchMark(on: on) }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .eye(let id, let title, let visible, let change):
            Button { change(!visible) } label: {
                RowContent(title: title, subtitle: nil) { EyeMark(visible: visible) }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .check(let id, let title, let checked, let subtitle, let swatch, let pick):
            Button(action: pick) {
                HStack(spacing: 18) {
                    if let swatch {
                        Circle().fill(swatch).frame(width: 30, height: 30)
                    }
                    RowContent(title: title, subtitle: subtitle) {
                        if checked { Text("✓").font(Fonts.rowTitle).foregroundStyle(Theme.sky) }
                    }
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .logoCheck(let id, let title, let checked, let subtitle, let logo, let pick):
            Button(action: pick) {
                HStack(spacing: 18) {
                    ChannelLogo(url: logo.flatMap(URL.init(string:)), name: title, size: CGSize(width: 72, height: 46))
                    RowContent(title: title, subtitle: subtitle) {
                        if checked { Text("✓").font(Fonts.rowTitle).foregroundStyle(Theme.sky) }
                    }
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .action(let id, let title, let subtitle, let perform):
            Button(action: perform) {
                HStack(spacing: 22) {
                    leading(id)
                    RowContent(title: title, subtitle: subtitle)
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .info(let id, let title, let value):
            Button {} label: {
                RowContent(title: title) {
                    Text(value).font(Fonts.rowValue).opacity(0.82).lineLimit(1)
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        case .netCard:
            NetVerdictCard(st: model.net.state)
        case .stat(let id, let title, let value, let subtitle, let icon, let warn):
            Button {} label: {
                HStack(spacing: 22) {
                    Image(systemName: icon).font(.system(size: 28, weight: .semibold)).frame(width: 44).opacity(0.85)
                    RowContent(title: title, subtitle: subtitle) {
                        if !value.isEmpty {
                            Text(value).font(Fonts.rowValue.monospacedDigit()).lineLimit(1)
                                .modifier(WarnTint(on: warn))
                        }
                    }
                }
            }
            .buttonStyle(FillRowStyle(sliding: true))
            .focused($focus, equals: id)
        }
    }

    // MARK: Títulos

    private func title(_ p: Page) -> String {
        switch p {
        case .root, .settingsGate: return s.t("Settings", "Definições")
        case .current: return s.t("Current channel", "Canal atual")
        case .audio: return s.t("Audio", "Áudio")
        case .subtitles: return s.t("Subtitles", "Legendas")
        case .hlsQuality: return s.r("hls_quality")
        case .connection: return s.r("connection")
        case .listTest: return s.r("probe_test_list")
        case .general: return s.t("General", "Geral")
        case .playback: return s.t("Playback", "Reprodução")
        case .picture: return s.r("picture_section")
        case .connectionSettings: return s.r("settings_connection")
        case .channelSettings: return s.r("manage_channels")
        case .zapping: return s.t("Channel switching", "Mudança de canal")
        case .appearance: return s.t("Appearance", "Aspeto")
        case .theme: return s.r("panel_style")
        case .sideButtons: return s.r("side_buttons")
        case .sideButtonOptions(let i): return s.r("side_button_n", "\(i + 1)")
        case .sideButtonPick(let i): return i.map { s.r("side_button_n", "\($0 + 1)") } ?? s.r("side_button_add")
        case .sideButtonPlaylist: return s.r("side_open_playlist")
        case .sideButtonGroup: return s.r("side_open_group")
        case .guide: return s.t("TV guide", "Guia de programação")
        case .parentalGate, .parental: return s.t("Parental controls", "Controlo parental")
        case .signOutGate: return s.t("Sign out of this TV", "Terminar sessão nesta TV")
        case .newPin: return s.t("New PIN", "PIN novo")
        case .lockedGroups: return s.t("Locked groups", "Grupos bloqueados")
        case .lockedChannels: return s.r("locked_channels")
        case .lists: return s.playlists
        case .proLineup: return s.r("pro_mode")
        case .playlist(let id): return model.playlists.first { $0.id == id }?.name ?? s.playlists
        case .groups: return s.groups
        case .groupCountries: return s.r("countries")
        case .channelGroups: return s.t("Channels", "Canais")
        case .channels(let g): return model.allGroups.first { $0.id == g }?.name ?? s.t("Channels", "Canais")
        case .account: return s.account
        case .licenses: return s.t("Licences", "Licenças")
        case .playbackHistory: return s.r("playback_history")
        case .topShelf: return "Top Shelf"
        case .pick(let key): return spec(key).title
        case .userAgent: return "User-Agent"
        case .epgPick(_, let logo, _): return logo ? s.t("Channel logo", "Logótipo do canal") : s.t("Guide channel", "Canal do guia")
        case .epgCountry(_, _, _, let name, _): return name
        case .epgSearchOther: return s.t("Search another name", "Procurar outro nome")
        case .logoSource: return s.t("Logo source", "Origem dos logótipos")
        case .epgCountries: return s.t("Guide by country", "Guia por país")
        case .groupsOrder: return s.t("Reorder groups", "Reordenar grupos")
        case .newPlaylistType: return s.t("New playlist", "Lista nova")
        case .playlistEdit(let id): return id == nil ? s.t("New playlist", "Lista nova") : s.t("Edit playlist", "Editar lista")
        case .formField(let key): return fieldTitle(key)
        case .report: return s.r("send_report")
        case .channelsOrder(let g): return model.allGroups.first { $0.id == g }?.name ?? s.t("Reorder channels", "Reordenar canais")
        case .extraEpg: return s.t("Extra guide", "Guia extra")
        case .channelName: return s.r("channel_rename")
        case .favoriteLists: return s.r("favorite_lists")
        case .favoriteListOptions(let id): return model.favoriteLists.first { $0.id == id }?.name ?? s.r("favorite_lists")
        case .favoriteListName: return s.r("favorite_list_rename")
        case .backupPlaylist: return s.r("backup_playlist")
        case .backupMode: return s.r("backup_mode")
        case .backupChannels: return s.r("backup_channels")
        case .backupChannelPick(let id, let key): return model.backupReview(id)?.main.byKey[key]?.name ?? s.r("backup_channel")
        }
    }

    // MARK: Páginas

    /// A página Ligação (como no Android): o veredicto, os números deste segundo, a rede e, com um problema, o que
    /// experimentar. Os números vêm do NetMonitor, que o PlayerScreen mede de segundo a segundo.
    private func connectionItems() -> [Item] {
        let net = model.net.state
        let problem = net.verdict == .slow || net.verdict == .gaps || net.verdict == .slowReply
        var list: [Item] = [.netCard("verdict"), .header("hnow", s.r("net_right_now"))]
        list.append(.stat("speed", s.r("net_speed"), net.gettingKbps.map { s.r("net_mbit", mbps($0)) } ?? "—",
                          subtitle: s.r("net_speed_sub"), icon: "arrow.down.circle", warn: net.verdict == .slow))
        let v = model.player.hudStream
        let codec: String = {
            let c = v.videoCodec.lowercased()
            if c.contains("264") || c.contains("avc") { return "H.264" }
            if c.contains("265") || c.contains("hevc") { return "H.265" }
            if c.contains("mpeg2") || c.contains("mp2v") { return "MPEG-2" }
            return v.videoCodec.uppercased()
        }()
        let videoInfo = [v.height > 0 ? "\(v.height)p" : nil, codec.isEmpty ? nil : codec,
                         v.fps > 0 ? String(format: "%.0f fps", v.fps) : nil].compactMap { $0 }.joined(separator: " · ")
        list.append(.stat("needs", s.r("net_needs"), net.needsKbps.map { s.r("net_mbit", mbps($0)) } ?? "—",
                          subtitle: videoInfo.isEmpty ? nil : videoInfo, icon: "play.circle", warn: false))
        list.append(.stat("ahead", s.r("net_ahead"), "\(net.bufferMs / 1000) s", subtitle: s.r("net_ahead_sub"),
                          icon: "square.stack.3d.down.right", warn: false))
        list.append(.stat("reply", s.r("net_reply"), net.replyMs.map { "\($0) ms" } ?? "—", subtitle: s.r("net_reply_sub"),
                          icon: "clock", warn: net.verdict == .slowReply))
        list.append(.stat("stops", s.r("net_stops"), "\(net.stops)", subtitle: s.r("net_stops_sub"), icon: "pause.circle",
                          warn: net.stops > 0))
        list.append(.header("htv", s.r("net_this_tv")))
        list.append(.stat("link", s.r("net_network"), s.netLink(net.link), subtitle: nil, icon: net.link.icon, warn: false))
        if problem {
            list.append(.header("htry", s.r("net_try")))
            if net.link.wifi {
                list.append(.stat("cable", s.r("net_use_cable"), "", subtitle: s.r("net_use_cable_sub"), icon: "cable.connector", warn: false))
            }
            list.append(pickItem("buffer", subtitle: s.r("net_buffer_sub")))
            // Só nas listas Xtream o servidor dá os dois formatos de cada canal.
            if model.content?.playlist.type == .xtream { list.append(pickItem("stream_format", subtitle: s.r("net_format_sub"))) }
        }
        list.append(.header("hopt", s.r("net_options")))
        list.append(.toggle("net_graph", s.r("net_graph"), model.prefs.netGraph, subtitle: s.r("net_graph_sub")) {
            model.setPref("net_graph", .bool($0))
        })
        list.append(.toggle("net_warnings", s.r("net_warnings"), model.prefs.netWarnings, subtitle: s.r("net_warnings_sub")) {
            model.setPref("net_warnings", .bool($0))
        })
        return list
    }

    /// O painel "Testar esta lista": uma lista e um guia, cada um com a resposta, o tempo, o tamanho e a contagem.
    private func listTestItems() -> [Item] {
        var list: [Item] = []
        if listProbe.running && listProbe.rows.isEmpty { list.append(.info("running", s.r("probe_list_testing"), "")) }
        if listProbe.portal { list.append(.info("portal", s.r("probe_list_portal"), "")) }
        for row in listProbe.rows {
            list.append(.header("h\(row.id)", row.title(s)))
            list.append(.info("v\(row.id)", row.verdictText(s), row.host))
            if let (detail, count) = row.detail(s) { list.append(.info("t\(row.id)", detail, count)) }
        }
        if listProbe.noGuide { list.append(.info("noguide", s.r("probe_list_no_guide"), "")) }
        return list
    }

    private func items(_ p: Page) -> [Item] {
        let prefs = model.prefs
        switch p {
        case .root:
            var list: [Item] = []
            if let version = model.updateVersion {
                list.append(.action("update", s.r("update_to", version),
                                    subtitle: s.t("Download GoatTV.ipa from github.com/GOAThings/GoatTV and install it again with your signing service",
                                                  "Descarrega o GoatTV.ipa em github.com/GOAThings/GoatTV e volta a instalá-lo com o teu serviço de assinatura")) {})
            }
            // No topo, sem secção: o canal a ver e a atualização (se houver). Depois as páginas, por secções.
            if let channel = model.current {
                list.insert(.nav("current", channel.name, subtitle: s.t("Current channel", "Canal atual"), to: .current), at: 0)
            }
            list += [
                .header("hwatch", s.r("section_watching")),
                .nav("playback", s.t("Playback", "Reprodução"), subtitle: s.r("playback_summary"), to: .playback),
                .nav("picture", s.r("picture_section"), subtitle: s.r("picture_summary"), to: .picture),
                .nav("connection", s.r("settings_connection"), subtitle: s.r("connection_summary"), to: .connectionSettings),
                .nav("zapping", s.t("Channel switching", "Mudança de canal"), subtitle: s.r("zapping_summary"), to: .zapping),
                .nav("guide", s.t("TV guide", "Guia de programação"), subtitle: s.r("guide_summary"), to: .guide),
                .header("hui", s.r("section_interface")),
                .nav("appearance", s.t("Appearance", "Aspeto"), subtitle: s.r("appearance_summary"), to: .appearance),
                .nav("channels", s.r("manage_channels"), subtitle: s.r("channels_summary"), to: .channelSettings),
                .nav("general", s.t("General", "Geral"), subtitle: s.r("general_summary"), to: .general),
                .header("hlib", s.r("section_library")),
                .nav("lists", s.playlists, subtitle: model.content?.playlist.name, to: .lists),
                .nav("parental", s.t("Parental controls", "Controlo parental"), subtitle: prefs.pinHash != nil ? s.t("On", "Ativo") : s.t("Off", "Desligado"),
                     to: prefs.pinHash != nil ? .parentalGate : .parental),
                .nav("account", s.account, subtitle: model.hasAccount ? model.email.map(Self.maskEmail) : s.t("No account (this TV only)", "Sem conta (só nesta TV)"), to: .account),
            ]
            return list

        case .current:
            guard let channel = model.current else { return [] }
            let player = model.player
            var list: [Item] = [
                .toggle("fav", s.t("Favourite", "Favorito"), model.isFavorite(channel), subtitle: channel.name) { _ in model.toggleMainFavorite(channel) },
            ]
            // Com um PIN definido: este canal passa a pedi-lo. Tirar o bloqueio pede o PIN (vai pelo Controlo parental).
            if prefs.pinHash != nil {
                let locked = model.isChannelLockedSetting(channel)
                list.append(.toggle("lockch", s.r("lock_channel"), locked, subtitle: s.r("lock_channel_sub")) { _ in
                    if locked { push(.parentalGate, from: "lockch") } else { model.toggleChannelLock(channel) }
                })
            }
            list += [
                .nav("audio", s.t("Audio", "Áudio"), value: trackName(player.audioTracks, player.currentAudio), to: .audio),
                .nav("name", s.r("channel_rename"), value: channel.name, subtitle: s.r("channel_name_sub"), to: .channelName),
                .nav("subs", s.t("Subtitles", "Legendas"), value: trackName(player.subtitleTracks, player.currentSubtitle), to: .subtitles),
                pickItem("aspect"),
                // (Os números do canal são no canto da imagem dele: as Definições fecham-se. Ver ChannelNumbers.)
                .action("info", s.r("stream_info"), subtitle: s.r("stats_info_sub")) { model.numbersAsked = false },
                .nav("net", s.r("connection"), value: s.netShort(model.net.state.verdict), to: .connection),
            ]
            // Com várias listas de favoritos, uma linha por lista logo a seguir ao Favorito (aqui marca-se, não se pergunta).
            if prefs.favoriteListsOn {
                list.insert(contentsOf: model.favoriteLists.map { l in
                    Item.toggle("favl:" + l.id, l.name, l.keys.contains(channel.key), subtitle: channel.name) { _ in model.toggleInFavoriteList(channel, l.id) }
                }, at: 1)
            }
            // O teletexto do canal (só quando o tem, e não só legendas): abre por cima do vídeo, as Definições fecham.
            if player.teletextPages?.available == true {
                list.append(.action("teletext", s.r("teletext")) { model.teletextRequest += 1 })
            }
            list += [
                .action("probe", s.r("probe_test_channel"), subtitle: s.r("probe_test_channel_sub")) { model.numbersAsked = true },
            ]
            // Só num HLS com mais de uma qualidade (como no Android, a seguir às legendas).
            if let q = player.hlsQuality, !q.options.isEmpty {
                let value = q.options.first { $0.index == q.selected }?.label ?? s.r("auto")
                list.insert(.nav("hls_quality", s.r("hls_quality"), value: value, to: .hlsQuality), at: 4)
            }
            list += guideItems(channel)
            return list

        case .audio:
            let tracks = model.player.audioTracks
            if tracks.isEmpty { return [.info("none", s.t("No audio tracks", "Sem faixas de áudio"), "")] }
            return tracks.map { (track: PlayerEngine.Track) -> Item in
                .check("a\(track.id)", track.name, track.id == model.player.currentAudio) {
                    model.player.selectAudio(track.id)
                    back()
                }
            }

        case .subtitles:
            let tracks = model.player.subtitleTracks
            // O atalho do aspeto das legendas, por baixo das faixas (as mesmas linhas de Definições → Player → Legendas).
            let look: [Item] = [.header("hlook", s.r("settings_appearance")),
                                pickItem("subtitle_size"), pickItem("subtitle_style"), pickItem("subtitle_position")]
            if tracks.isEmpty { return [.info("none", s.t("No subtitles", "Sem legendas"), "")] + look }
            return tracks.map { (track: PlayerEngine.Track) -> Item in
                .check("s\(track.id)", track.id < 0 ? s.t("Off", "Desligadas") : track.name, track.id == model.player.currentSubtitle) {
                    model.player.selectSubtitle(track.id)
                    back()
                }
            } + look

        case .hlsQuality:
            guard let q = model.player.hlsQuality, !q.options.isEmpty else { return [.info("none", s.r("no_tracks"), "")] }
            let auto = Item.check("q-1", s.r("auto"), q.selected < 0, subtitle: q.label) {
                model.player.selectHlsQuality(-1)
                back()
            }
            return [auto] + q.options.map { (option: HlsQualityControl.Now.Option) -> Item in
                .check("q\(option.index)", option.label, option.index == q.selected) {
                    model.player.selectHlsQuality(option.index)
                    back()
                }
            }

        case .connection:
            return connectionItems()

        case .listTest:
            return listTestItems()

        case .general:
            return [
                .toggle("exit_confirm", s.t("Confirm exit with a second Back", "Confirmar saída com 2.º Voltar"), prefs.exitConfirm) {
                    model.setPref("exit_confirm", .bool($0))
                },
                pickItem("idle_stop", subtitle: s.r("idle_stop_sub")),
            ]

        case .picture:
            // A ordem do Android TV (SettingsCatalog, página da imagem).
            // O AFR precisa de "Igualar a frame rate" ligado no Apple TV: desligado, a linha diz onde o ligar.
            let afrHint = prefs.afrMode != Prefs.AfrMode.off && model.player.displayMatchingEnabled == false
                ? s.t("Turn on Match Frame Rate in the Apple TV settings (Video and Audio → Match Content)",
                      "Liga Igualar a frame rate nas definições do Apple TV (Vídeo e áudio → Igualar conteúdo)")
                : s.r("afr_sub")
            return [
                pickItem("aspect"),
                .toggle("auto_crop", s.r("auto_crop"), prefs.autoCrop, subtitle: s.r("auto_crop_sub")) {
                    model.setPref("auto_crop", .bool($0))
                },
                pickItem("deinterlace"),
                pickItem("afr", subtitle: afrHint),
                pickItem("afr_fallback", subtitle: s.r("afr_fallback_sub")),
                pickItem("hdr"),
                // Os ajustes (as mesmas chaves do Android): não se aplicam ao HDR, aos 10 bits nem ao 4K.
                pickItem("picture_brightness", subtitle: s.r("picture_sub_apple")),
                pickItem("picture_contrast", subtitle: s.r("picture_sub_apple")),
                pickItem("picture_saturation", subtitle: s.r("picture_sub_apple")),
                pickItem("picture_sharpness", subtitle: s.r("picture_sub_apple")),
                // Aumentar a imagem: na Apple é o MetalFX, ligado ou não (guarda-se "sharp", um dos valores do Android).
                .toggle("upscale", s.r("upscale"), prefs.upscale != "off", subtitle: s.r("upscale_sub_apple")) {
                    model.setPref("upscale", .string($0 ? "sharp" : "off"))
                },
                .action("picture_reset", s.r("picture_reset")) { model.setPrefs(Prefs.pictureReset) },
            ]

        case .connectionSettings:
            return [
                pickItem("buffer"), pickItem("hls_quality", subtitle: s.r("hls_quality_sub")),
                pickItem("reconnect_seconds"),
                // Esquece as fontes que falharam: os canais voltam a abrir primeiro pela lista principal.
                .action("failovers_clear", s.r("failovers_clear"), subtitle: s.r("failovers_clear_sub")) { model.clearFailovers() },
                .header("hadv", s.r("settings_advanced")),
                pickItem("stream_format"),
                .nav("ua", "User-Agent", value: prefs.userAgent.isEmpty ? s.t("Default", "Predefinido") : prefs.userAgent,
                     subtitle: s.t("For providers that block the default one", "Para fornecedores que bloqueiam o predefinido"), to: .userAgent),
            ]

        case .channelSettings:
            return [
                pickItem("startup"),
                pickItem("sort"),
                .nav(FavoriteLists.onKey, s.r("favorite_lists"), value: s.r(prefs.favoriteListsOn ? "on" : "off"),
                     subtitle: s.r("favorite_lists_sub"), to: .favoriteLists),
                .toggle("show_numbers", s.t("Channel numbers", "Números dos canais"), prefs.showNumbers) { model.setPref("show_numbers", .bool($0)) },
                .toggle("show_logos", s.t("Channel logos", "Logos dos canais"), prefs.showLogos) { model.setPref("show_logos", .bool($0)) },
                .nav("logo_source", s.t("Logo source", "Origem dos logótipos"), value: logoSourceLabel(prefs.logoSource), to: .logoSource),
                .toggle("epg_in_list", s.t("Current show in the list", "Programa atual na lista"), prefs.epgInList,
                        subtitle: s.t("What's on, on every channel", "O que está a dar em cada canal")) { model.setPref("epg_in_list", .bool($0)) },
            ]

        case .playback:
            // A ordem do Android TV (SettingsCatalog): a pausa, o som, as legendas e as gravações.
            return [
                .toggle("timeshift", s.r("timeshift"), prefs.timeshift, subtitle: s.r("timeshift_sub")) {
                    model.setPref("timeshift", .bool($0))
                },
                .toggle("protect_paused", s.r("protect_paused"), prefs.protectPaused, subtitle: s.r("protect_paused_sub")) {
                    model.setPref("protect_paused", .bool($0))
                },
                .toggle("freeze_frame", s.r("freeze_frame"), prefs.freezeFrame, subtitle: s.r("freeze_frame_sub")) {
                    model.setPref("freeze_frame", .bool($0))
                },
                .header("audio", s.t("Audio", "Áudio")),
                pickItem("audio_language", subtitle: s.r("audio_language_sub")),
                .toggle("audio_passthrough", s.t("Audio passthrough", "Passthrough de áudio"), prefs.audioPassthrough,
                        subtitle: s.t("Dolby and DTS go straight to the receiver or TV", "Dolby e DTS seguem para o recetor ou a TV")) {
                    model.setPref("audio_passthrough", .bool($0))
                },
                .toggle("surround_default", s.r("surround_default"), prefs.surroundDefault, subtitle: s.r("surround_default_sub")) {
                    model.setPref("surround_default", .bool($0))
                },
                pickItem("audio_delay_ms", subtitle: s.r("audio_delay_sub")),
                pickItem("audio_level", subtitle: s.r("audio_level_sub")),
                pickItem("audio_voices", subtitle: s.r("audio_voices_sub")),
                .header("hsubs", s.r("subtitles")),
                pickItem("subtitle_language", subtitle: s.r("subtitle_language_sub")),
                pickItem("subtitle_size"),
                pickItem("subtitle_style", subtitle: s.r("subtitle_style_sub")),
                pickItem("subtitle_position"),
                .header("hrec", s.r("recordings")),
                pickItem("record_padding_before_min", subtitle: s.r("recording_padding_sub")),
                pickItem("record_padding_after_min", subtitle: s.r("recording_padding_sub")),
                pickItem("record_keep_days", subtitle: s.r("recording_days_sub")),
            ]

        case .zapping:
            return [
                pickItem("up_down"),
                .toggle("reverse_zap", s.t("Reverse ↑/↓", "Inverter ↑/↓"), prefs.reverseZap,
                        subtitle: s.t("↑ goes to the next channel", "↑ passa para o canal seguinte")) { model.setPref("reverse_zap", .bool($0)) },
                pickItem("zap_delay_ms", subtitle: s.r("zap_delay_sub")),
                pickItem("info_seconds"),
                .toggle("hud_recents", s.r("hud_recents"), prefs.hudRecents, subtitle: s.r("hud_recents_sub")) { model.setPref("hud_recents", .bool($0)) },
                pickItem("back_action"),
            ]

        case .appearance:
            let beside = prefs.theme == Prefs.ListStyle.beside
            var list: [Item] = [
                .header("hlang", s.r("section_language_text")),
                pickItem("language"),
                pickItem("ui_scale"),
                pickItem("text_size"),
                .header("hpanels", s.r("section_panels_colour")),
                .nav("panel_style", s.r("panel_style"), value: SideActions.themeName(prefs.theme, s), subtitle: beside ? SideActions.themeSub(prefs.theme, s) : nil, to: .theme),
            ]
            if beside { list.append(pickItem("beside_color", subtitle: s.r("beside_background_sub"))) }
            list.append(.nav("side_buttons", s.r(beside ? "beside_own" : "side_buttons"),
                             value: prefs.sideButtons.isEmpty ? s.r("none") : s.r("side_buttons_count", "\(prefs.sideButtons.count)", "\(AppModel.sideButtonsMax)"),
                             subtitle: s.r("side_buttons_sub"), to: .sideButtons))
            // Ao lado da imagem não há painéis: nem largura, nem vidro, nem contorno.
            if !beside { list.append(pickItem("panel_width")) }
            list.append(pickItem("accent"))
            // No tema Sombra não há vidro; e com o foco suave também não há contorno (o seletor branco ainda o usa
            // nas Definições).
            if !beside, prefs.panelLook != Prefs.PanelLook.shadow { list.append(contentsOf: [pickItem("selector_style"), pickItem("outline_color")]) }
            if !beside, prefs.panelStyle == Prefs.PanelLook.glass { list.append(contentsOf: (RealGlass.available ? [pickItem("glass_blur")] : []) + [pickItem("glass_opacity")]) }
            // A cor é só do guia com a imagem em cima.
            list.append(pickItem("guide_style"))
            if prefs.guideStyle == Prefs.GuideStyle.stage { list.append(pickItem("guide_color")) }
            list.append(pickItem("opening", subtitle: prefs.afrMode == Prefs.AfrMode.off ? nil : s.r("opening_afr")))
            list.append(pickItem("panel_timeout"))
            return list

        case .theme:
            // Vidro, Sombra, Sólido (os painéis pretos em dois tons do Modo TV Pro) ou ao lado da imagem.
            var list: [Item] = Prefs.Themes.all.map { theme in
                .check("theme_\(theme)", SideActions.themeName(theme, s), prefs.theme == theme, subtitle: SideActions.themeSub(theme, s)) { choose(theme: theme) }
            }
            if prefs.theme == Prefs.PanelLook.shadow {
                list.append(.toggle("white_selector", s.r("panel_style_shadow_white"), prefs.whiteSelector, subtitle: s.r("white_selector_sub")) {
                    model.setPref("white_selector", .bool($0))
                })
            }
            return list

        case .sideButtons:
            // Aqui OK num botão abre as opções dele (no Android é manter OK; as listas do tvOS não têm).
            let buttons = prefs.sideButtons
            let max = AppModel.sideButtonsMax
            var list: [Item] = buttons.enumerated().map { i, action in
                .nav("sb:\(i)", "\(i + 1)   " + SideActions.label(action, model), subtitle: SideActions.cycleHint(action, s), to: .sideButtonOptions(i))
            }
            let full = buttons.count >= max
            list.append(.action("sb:add", s.r("side_button_add"),
                                subtitle: full ? s.r("side_buttons_full", "\(max)") : s.r("side_buttons_count", "\(buttons.count)", "\(max)")) {
                if full { model.showToast(s.r("side_buttons_full", "\(max)")) } else { push(.sideButtonPick(nil), from: "sb:add") }
            })
            return list

        case .sideButtonOptions(let i):
            var buttons = prefs.sideButtons
            guard buttons.indices.contains(i) else { return [] }
            var list: [Item] = [.nav("change", s.r("side_button_change"), to: .sideButtonPick(i))]
            if i > 0 {
                list.append(.action("up", s.r("side_button_move") + " ↑") {
                    buttons.swapAt(i, i - 1)
                    model.setSideButtons(buttons)
                    replace(.sideButtonOptions(i - 1))
                })
            }
            if i < buttons.count - 1 {
                list.append(.action("down", s.r("side_button_move") + " ↓") {
                    buttons.swapAt(i, i + 1)
                    model.setSideButtons(buttons)
                    replace(.sideButtonOptions(i + 1))
                })
            }
            list.append(.action("remove", s.r("side_button_remove")) {
                buttons.remove(at: i)
                model.setSideButtons(buttons)
                popToSideButtons()
            })
            return list

        case .sideButtonPick(let index):
            let buttons = prefs.sideButtons
            let current: String? = index.flatMap { buttons.indices.contains($0) ? buttons[$0] : nil }
            func pick(_ action: String?) {
                var updated = buttons
                if let i = index, updated.indices.contains(i) {
                    if let action { updated[i] = action } else { updated.remove(at: i) }
                } else if let action {
                    updated.append(action)
                }
                model.setSideButtons(updated)
                popToSideButtons()
            }
            // As que já estão noutro botão não se escolhem.
            func row(_ action: String) -> Item {
                let label = SideActions.label(action, model)
                if buttons.contains(action), action != current { return .info("a:" + action, label, s.r("side_button_added")) }
                return .check("a:" + action, label, action == current, subtitle: SideActions.cycleHint(action, s)) { pick(action) }
            }
            var list: [Item] = []
            if index != nil { list.append(.check("none", s.r("none"), current == nil) { pick(nil) }) }
            for section in SideActions.sections(s) {
                list.append(.header("h_" + section.id, section.title))
                list += section.actions.map(row)
            }
            let lists = model.playlists.filter { !ProLineup.isPro($0.id) }
            if !lists.isEmpty {
                let chosen = current.flatMap(SideActions.playlistId).flatMap { id in lists.first { $0.id == id }?.name }
                list.append(.nav("playlist", s.r("side_open_playlist"), value: chosen, to: .sideButtonPlaylist(index)))
            }
            // Um grupo da lista aberta (o botão muda para ela antes, se estiver noutra).
            if let open = model.content?.playlist.id {
                let chosenGroup = current.flatMap(SideActions.groupOf).flatMap { g in g.playlist == open ? model.groups.first { $0.id == g.group }?.name : nil }
                list.append(.nav("group", s.r("side_open_group"), value: chosenGroup, to: .sideButtonGroup(index)))
            }
            return list

        case .sideButtonGroup(let index):
            guard let open = model.content?.playlist else { return [] }
            let buttons = prefs.sideButtons
            let current: String? = index.flatMap { buttons.indices.contains($0) ? buttons[$0] : nil }
            return model.groups.map { g in
                let action = SideActions.group(open.id, g.id)
                if buttons.contains(action), action != current { return .info("g:" + g.id, g.name, s.r("side_button_added")) }
                return .check("g:" + g.id, g.name, action == current, subtitle: open.name) {
                    var updated = buttons
                    if let i = index, updated.indices.contains(i) { updated[i] = action } else { updated.append(action) }
                    model.setSideButtons(updated)
                    popToSideButtons()
                }
            }

        case .sideButtonPlaylist(let index):
            let buttons = prefs.sideButtons
            let current: String? = index.flatMap { buttons.indices.contains($0) ? buttons[$0] : nil }
            return model.playlists.filter { !ProLineup.isPro($0.id) }.map { p in
                let action = SideActions.playlistPrefix + p.id
                if buttons.contains(action), action != current { return .info("p:" + p.id, p.name, s.r("side_button_added")) }
                return .check("p:" + p.id, p.name, action == current, subtitle: p.type == .xtream ? "Xtream Codes" : p.type.label) {
                    var updated = buttons
                    if let i = index, updated.indices.contains(i) { updated[i] = action } else { updated.append(action) }
                    model.setSideButtons(updated)
                    popToSideButtons()
                }
            }

        case .guide:
            return [
                // Atualizar já, também aqui (é onde se procura; a mesma ação está nas Listas), como no Android.
                .action("epg_now", s.r("refresh_epg")) { model.refreshEpg() },
                pickItem("epg_refresh_hours"),
                pickItem("epg_offset_min"),
                pickItem("catchup_offset_min", subtitle: s.r("catchup_offset_sub")),
                pickItem("epg_past_hours", subtitle: s.r("epg_past_sub")),
                pickItem("epg_future_hours"),
                .toggle("reminder_switch", s.r("reminder_switch"), prefs.reminderSwitch, subtitle: s.r("reminder_switch_sub")) {
                    model.setPref("reminder_switch", .bool($0))
                },
            ]

        case .parental:
            if prefs.pinHash == nil {
                return [.action("setpin", s.t("Set a PIN", "Definir PIN"),
                                subtitle: s.r("set_pin_sub")) { push(.newPin, from: "setpin") }]
            }
            return [
                .nav("locked", s.t("Locked groups", "Grupos bloqueados"), value: "\(prefs.lockedGroups.filter { $0.hasPrefix((model.content?.playlist.id ?? "") + ":") }.count)", to: .lockedGroups),
                .nav("lockedch", s.r("locked_channels"), value: "\(prefs.lockedChannels.filter { $0.hasPrefix((model.content?.playlist.id ?? "") + ":") }.count)", to: .lockedChannels),
                .toggle("settings_pin", s.t("Protect settings", "Proteger as Definições"), prefs.settingsPin,
                        subtitle: s.t("Ask for the PIN to open them", "Pedir o PIN para as abrir")) { model.setPref("settings_pin", .bool($0)) },
                .action("changepin", s.t("Change PIN", "Mudar o PIN")) { push(.newPin, from: "changepin") },
                .action("removepin", confirm == "removepin" ? s.t("Press again to confirm", "Carrega outra vez para confirmar") : s.t("Remove PIN", "Tirar o PIN"),
                        subtitle: s.t("Unlocks every group", "Desbloqueia todos os grupos")) {
                    if confirm == "removepin" {
                        model.setPin(nil)
                        confirm = nil
                    } else {
                        confirm = "removepin"
                    }
                },
            ]

        case .lockedGroups:
            var list: [Item] = [.header("h", s.t("Ask for the PIN to open", "Pedir o PIN para abrir"))]
            list += model.allGroups.map { (g: ChannelGroup) -> Item in
                .toggle("g:\(g.id)", g.name, model.isGroupLockable(g.id)) { _ in model.toggleGroupLock(g.id) }
            }
            return list

        // Os canais com PIN desta lista: desligar aqui (já com o PIN dado para entrar no Controlo parental).
        case .lockedChannels:
            let locked = model.lockedChannels()
            if locked.isEmpty { return [.info("empty", s.r("locked_channels_empty"), "")] }
            return locked.map { (ch: Channel) -> Item in
                .toggle("c:\(ch.key)", ch.name, model.isChannelLockedSetting(ch)) { _ in model.toggleChannelLock(ch) }
            }

        case .lists:
            // Modo TV Pro: uma lista só, feita com todas estas (ver ProLineup).
            var list: [Item] = [
                .nav("pro", s.r("pro_mode"), value: prefs.proLineup.map { ProContent.lineupName($0, s) } ?? s.r("off"),
                     subtitle: s.r("pro_mode_sub"), to: .proLineup),
            ]
            list += model.playlists.map { (p: Playlist) -> Item in
                .nav("p:\(p.id)", p.name, value: p.id == model.content?.playlist.id ? s.t("In use", "Em uso") : nil,
                     subtitle: p.type == .xtream ? "Xtream Codes" : p.type.label, to: .playlist(p.id))
            }
            list.append(.nav("add", s.t("Add playlist", "Juntar lista"), subtitle: model.hasAccount ? "Xtream Codes, M3U" : "Xtream Codes, M3U, Stalker", to: .newPlaylistType))
            if model.hasAccount {
                list.append(.info("site", s.t("Also at", "Também em"), "thegoat.systems"))
            }
            list += [
                .action("epg", s.t("Update TV guide now", "Atualizar o guia agora")) { model.refreshEpg() },
                .header("hr", s.t("Updates", "Atualizações")),
                pickItem("playlist_refresh_hours"),
                pickItem("epg_refresh_hours"),
            ]
            return list

        case .proLineup:
            var list: [Item] = [
                .check("pro_off", s.r("off"), prefs.proLineup == nil) { model.setProLineup(nil) },
            ]
            list += model.proLineupChoices().map { (id: String) -> Item in
                .check("pro_\(id)", ProContent.lineupName(id, s), prefs.proLineup == id) { model.setProLineup(id) }
            }
            return list

        case .playlist(let id):
            guard let playlist = model.playlists.first(where: { $0.id == id }) else { return [] }
            let isCurrent = playlist.id == model.content?.playlist.id
            var list: [Item] = []
            if !isCurrent {
                list.append(.action("use", s.t("Use this playlist", "Usar esta lista")) {
                    // No Modo TV Pro, isto desliga-o (as outras mudanças de lista só refazem a lista única).
                    model.switchPlaylist(playlist, leavePro: true)
                    onClose()
                })
            }
            // A assinatura da conta Xtream (só da lista aberta: é a que tem a conta lida).
            if isCurrent, let until = s.subscription(of: model.content?.account) {
                list.append(.info("sub", s.r("subscription"), until))
            }
            if prefs.proLineup != nil {
                list.append(.toggle("pro_use", s.r("pro_use_list"), !prefs.proSkip.contains(id), subtitle: s.r("pro_use_list_sub")) {
                    model.setProMember(id, $0)
                })
            }
            list.append(.action("reload", s.t("Reload channels", "Recarregar canais"),
                                subtitle: s.t("Download the playlist again", "Voltar a descarregar a lista")) {
                if isCurrent { model.reloadPlaylist() } else { model.switchPlaylist(playlist) }
                onClose()
            })
            // Lista de reserva: quando um canal em direto não abre aqui, o mesmo canal de outra lista (como no Android).
            if model.playlists.contains(where: { $0.id != id }) {
                list.append(.nav("backup", s.r("backup_playlist"), value: model.backupOf(id)?.name ?? s.r("backup_playlist_none"),
                                 subtitle: model.backupSubtitle(id), to: .backupPlaylist(id)))
                if model.backupOf(id) != nil {
                    // Automático (o ChannelMatch, com as escolhas à mão por cima) ou só os canais escolhidos à mão.
                    list.append(.nav("backupmode", s.r("backup_mode"),
                                     value: model.backupManual(id) ? s.r("backup_mode_manual") : s.r("backup_channel_auto"), to: .backupMode(id)))
                    list.append(.nav("backupchannels", s.r("backup_channels"), subtitle: s.r("backup_channels_sub"), to: .backupChannels(id)))
                }
            }
            list.append(.action("probe", s.r("probe_test_list"), subtitle: s.r("probe_test_list_sub")) {
                listProbe.clear()
                listProbe.start(playlist, knownGuideURL: isCurrent ? model.content?.guideUrl : nil)
                push(.listTest(id), from: "probe")
            })
            list.append(.header("horg", s.t("Organise", "Organizar")))
            list.append(.toggle("merge", s.r("merge_variants"), prefs.mergeVariants.contains(id), subtitle: s.r("merge_variants_sub")) { model.setMergeVariants(id, $0) })
            if prefs.ruleCount(id) > 0 { list.append(.info("rules", s.r("name_rules"), "\(prefs.ruleCount(id)) · thegoat.systems")) }
            if isCurrent {
                let hidden = prefs.hiddenGroups.filter { $0.hasPrefix(id + ":") }.count
                list.append(.nav("groups", s.groups, subtitle: hidden == 0 ? s.t("All visible", "Todos visíveis") : s.t("%@ hidden", "%@ escondidos", "\(hidden)"), to: .groups))
                list.append(.nav("channels", s.t("Channels", "Canais"), subtitle: s.t("Hide channels", "Esconder canais"), to: .channelGroups))
            } else {
                list.append(.info("orgfirst", s.t("Use this playlist to organise it", "Usa esta lista para a organizar"), ""))
            }
            list.append(.header("hepg", s.t("TV guide", "Guia de programação")))
            let extra = prefs.extraEpg[id]
            list.append(.nav("epgextra", s.t("Extra guide", "Guia extra"), value: extra.flatMap { URL(string: $0)?.host } ?? s.t("None", "Nenhum"),
                             subtitle: s.t("For the channels this playlist's guide doesn't have", "Para os canais que o guia da lista não tem"), to: .extraEpg(id)))
            if extra != nil {
                list.append(.action("epgextraoff", s.t("Remove extra guide", "Tirar o guia extra")) { model.setExtraEpg(id, nil) })
            }
            list.append(.nav("edit", s.t("Edit", "Editar"), to: .playlistEdit(id)))
            list.append(.action("delete", confirm == "delete" ? s.t("Press again to delete", "Carrega outra vez para apagar") : s.t("Delete playlist", "Apagar lista"),
                                subtitle: model.hasAccount ? s.t("From the account, on every TV", "Da conta, em todas as TVs") : s.t("From this TV", "Desta TV")) {
                if confirm == "delete" {
                    confirm = nil
                    Task {
                        if let error = await model.deletePlaylist(playlist) {
                            model.showToast(error)
                        } else {
                            model.showToast(s.t("Playlist deleted", "Lista apagada"))
                            back()
                        }
                    }
                } else {
                    confirm = "delete"
                }
            })
            if isCurrent, model.hasAccount {
                list.append(.nav("epgcountry", s.t("Guide by country", "Guia por país"),
                                 subtitle: s.t("Channels with the same name use that country's guide", "Os canais com o mesmo nome passam a usar o guia desse país"),
                                 to: .epgCountries))
                if !model.epgMappings.isEmpty {
                    list.append(.action("epgreset", confirm == "epgreset" ? s.t("Press again to confirm", "Carrega outra vez para confirmar")
                                            : s.t("Use the playlist's guide on every channel", "Usar o guia da lista em todos os canais"),
                                        subtitle: s.t("Undoes every guide change in this playlist", "Desfaz todas as trocas de guia desta lista")) {
                        if confirm == "epgreset" {
                            model.resetEpgMappings()
                            confirm = nil
                        } else {
                            confirm = "epgreset"
                        }
                    })
                }
            }
            return list

        case .groups:
            var list: [Item] = []
            // Com muitos países na lista (quando os grupos se percebem), primeiro os países.
            let countries = model.groupCountryCounts
            if countries.filter({ $0.code != GroupCountry.none }).count > 1 {
                let chosen = model.groupCountries
                list.append(.nav("countries", s.r("countries"),
                                 subtitle: chosen.isEmpty ? s.r("countries_all") : s.r("countries_some", "\(chosen.count)", "\(countries.count)"),
                                 to: .groupCountries))
            }
            list += [
                .nav("reorder", s.t("Reorder groups", "Reordenar grupos"),
                     subtitle: s.t("OK to pick up a group, ↑/↓ to move it, OK to drop it", "OK para pegar num grupo, ↑/↓ para o mover, OK para largar"), to: .groupsOrder),
                .action("resetorder", s.t("Restore the playlist's order", "Repor a ordem da lista"),
                        subtitle: s.t("Back to the provider's order", "Volta à ordem do fornecedor")) { model.resetGroupOrder() },
                .header("h", s.r("visible_groups")),
            ]
            list.append(.eye("show_favorites_group", s.favorites, prefs.showFavoritesGroup) { model.setPref("show_favorites_group", .bool($0)) })
            list.append(.eye("show_all_group", s.all, prefs.showAllGroup) { model.setPref("show_all_group", .bool($0)) })
            list.append(.eye("show_recent_group", s.recents, prefs.showRecentGroup) { model.setPref("show_recent_group", .bool($0)) })
            list += model.allGroups.map { (g: ChannelGroup) -> Item in
                .eye("g:\(g.id)", g.name, !model.isGroupHidden(g.id)) { visible in model.setGroupHidden(g.id, !visible) }
            }
            return list

        case .groupCountries:
            let chosen = model.groupCountries
            var list: [Item] = []
            if !chosen.isEmpty { list.append(.action("clear", s.r("countries_clear")) { model.clearGroupCountries() }) }
            list.append(.header("h", s.r("countries_header")))
            // Sem filtro nenhum está marcado (tudo à vista); marcar um passa a mostrar só os grupos desse.
            let locale = Locale(identifier: s.lang)
            list += model.groupCountryCounts.map { c -> Item in
                .check("c:\(c.code)", GroupCountry.name(c.code, locale: locale, noneName: s.r("countries_none")), chosen.contains(c.code),
                       subtitle: s.plural("groups_count", c.count)) { model.setGroupCountry(c.code, !chosen.contains(c.code)) }
            }
            return list

        case .channelGroups:
            return model.allGroups.map { (g: ChannelGroup) -> Item in
                let all = model.groupChannels(g.id, includeHidden: true)
                let visible = all.filter { !model.isChannelHidden($0) }.count
                return .nav("g:\(g.id)", g.name, value: visible == all.count ? "\(all.count)" : "\(visible) / \(all.count)", to: .channels(g.id))
            }

        case .channels(let g):
            var list: [Item] = [
                .nav("reorder", s.t("Reorder channels", "Reordenar canais"),
                     subtitle: s.t("OK to pick up a channel, ↑/↓ to move it, OK to drop it", "OK para pegar num canal, ↑/↓ para o mover, OK para largar"), to: .channelsOrder(g)),
                .action("resetorder", s.t("Restore the playlist's order", "Repor a ordem da lista"),
                        subtitle: s.t("Back to the provider's order", "Volta à ordem do fornecedor")) { model.resetChannelOrder(g) },
                .header("h", s.r("visible_channels")),
            ]
            list += model.groupChannels(g, includeHidden: true).map { (ch: Channel) -> Item in
                .eye("c:\(ch.key)", ch.name, !model.isChannelHidden(ch)) { visible in model.setChannelHidden(ch, !visible) }
            }
            return list

        case .account where !model.hasAccount:
            var list: [Item] = [
                .info("email", s.account, s.t("No account (this TV only)", "Sem conta (só nesta TV)")),
                .action("connect", s.t("Connect a GOAT account", "Ligar uma conta GOAT"),
                        subtitle: s.t("Playlists and settings on every device", "Listas e definições em todos os aparelhos")) { model.connectAccount() },
                .action("version", s.r("check_updates"), subtitle: model.appVersion) { model.checkForUpdate(force: true) },
                .nav("licenses", s.t("Licences", "Licenças"), value: "GPL-3.0", to: .licenses),
                .nav("history", s.r("playback_history"), subtitle: s.r("playback_history_sub"), to: .playbackHistory),
                reportItem,
                // A Apple TV não tem browser: mostra-se o endereço para abrir no telemóvel.
                .info("privacy", s.r("privacy_policy"), "thegoat.systems/privacy"),
            ]
            if model.topShelfStatus != nil { list.append(.nav("topshelf", "Top Shelf", to: .topShelf)) }
            return list

        case .account:
            var list: [Item] = [
                .info("email", s.account, model.email.map(Self.maskEmail) ?? "—"),
                .info("device", s.t("This TV", "Esta TV"), model.deviceName ?? "—"),
                .action("logout", confirm == "logout" ? s.t("Press again to confirm", "Carrega outra vez para confirmar") : s.t("Sign out of this TV", "Terminar sessão nesta TV")) {
                    if confirm != "logout" {
                        confirm = "logout"
                    } else if model.signOutNeedsPin {
                        push(.signOutGate, from: "logout")
                    } else {
                        model.signOut()
                    }
                },
                .action("version", s.r("check_updates"), subtitle: model.appVersion) { model.checkForUpdate(force: true) },
                .nav("licenses", s.t("Licences", "Licenças"), value: "GPL-3.0", to: .licenses),
                .nav("history", s.r("playback_history"), subtitle: s.r("playback_history_sub"), to: .playbackHistory),
                reportItem,
                // A Apple TV não tem browser: mostra-se o endereço para abrir no telemóvel.
                .info("privacy", s.r("privacy_policy"), "thegoat.systems/privacy"),
                .info("delete", s.r("delete_account"), "thegoat.systems/account/delete"),
            ]
            if model.topShelfStatus != nil { list.append(.nav("topshelf", "Top Shelf", to: .topShelf)) }
            return list

        case .topShelf:
            guard let st = model.topShelfStatus else { return [] }
            func groups(_ list: [String]?) -> String {
                guard let list else { return s.t("No profile", "Sem perfil") }
                return list.isEmpty ? s.t("None", "Nenhum") : list.joined(separator: ", ")
            }
            return [
                .info("ts-state", s.t("State", "Estado"), st.shared == nil ? s.t("No shared folder", "Sem pasta partilhada") : s.t("Shared folder OK", "Pasta partilhada OK")),
                .info("ts-shared", "App Group", st.shared ?? "—"),
                .info("ts-app", s.t("App signature", "Assinatura da app"), groups(st.appGroups)),
                .info("ts-ext", s.t("Extension signature", "Assinatura da extensão"), groups(st.extensionGroups)),
                .info("ts-run", s.t("Extension last ran", "A extensão correu"), st.lastRun ?? s.t("Never", "Nunca")),
            ]

        // O diário do player (o mesmo que vai no relatório), da linha mais recente para a mais antiga.
        case .playbackHistory:
            let lines = Journal.entries
            if lines.isEmpty { return [.info("empty", s.r("playback_history_empty"), "")] }
            return lines.enumerated().map { i, line in .info("h\(i)", line.text, line.time) }

        case .licenses:
            return [
                .info("goattv", "GoatTV", "GPL-3.0"),
                // O que o motor (o GoatCore) traz.
                .info("ffmpeg", "FFmpeg (FFmpegBuild)", "LGPL-2.1"),
                .info("dovi", "libdovi", "MIT"),
            ]

        case .backupPlaylist(let id):
            let current = model.backupOf(id)?.id
            let none: Item = .check("none", s.r("backup_playlist_none"), current == nil) {
                model.setBackupPlaylist(id, nil)
                back()
            }
            return [none] + model.playlists.filter { $0.id != id }.map { p in
                .check("b:" + p.id, p.name, current == p.id) {
                    model.setBackupPlaylist(id, p.id)
                    back()
                }
            }

        case .backupMode(let id):
            let manual = model.backupManual(id)
            return [
                .check("auto", s.r("backup_channel_auto"), !manual) { model.setBackupManual(id, false); back() },
                .check("manual", s.r("backup_mode_manual"), manual) { model.setBackupManual(id, true); back() },
            ]

        case .pick(let key):
            let sp = spec(key)
            return sp.options.indices.map { (i: Int) -> Item in
                let option = sp.options[i]
                return .check("o\(i)", option.label, option.value == sp.current, swatch: option.swatch) {
                    choose(key, option.value)
                    back()
                }
            }

        case .epgPick, .epgCountry, .logoSource, .epgCountries:
            return remoteItems(p)

        case .newPlaylistType:
            var types: [Item] = [
                .action("xtream", "Xtream Codes", subtitle: s.t("Server, username and password", "Servidor, utilizador e password")) {
                    form = PlaylistForm(type: .xtream)
                    replace(.playlistEdit(nil))
                },
                .action("m3u", s.t("M3U playlist", "Lista M3U"), subtitle: s.t("A link to an .m3u file", "Um endereço de um ficheiro .m3u")) {
                    form = PlaylistForm(type: .m3u)
                    replace(.playlistEdit(nil))
                },
            ]
            // As listas Stalker só existem sem conta: com conta, o site expõe o portal como M3U.
            if !model.hasAccount {
                types.append(.action("stalker", "Stalker / MAC", subtitle: s.t("Portal address and authorized MAC address", "Endereço do portal e endereço MAC autorizado")) {
                    form = PlaylistForm()
                    form.setType(.stalker, deviceMac: model.deviceMac)
                    replace(.playlistEdit(nil))
                })
            }
            return types

        case .playlistEdit(let id):
            func field(_ key: String, optional: Bool = false, subtitle: String? = nil) -> Item {
                let value = fieldValue(key)
                let shown = value.isEmpty ? (optional ? s.t("Optional", "Opcional") : "—") : (key == "pass" ? String(repeating: "•", count: min(8, value.count)) : value)
                return .nav(key, fieldTitle(key), value: shown, subtitle: subtitle, to: .formField(key))
            }
            let typeName = form.type == .xtream ? "Xtream Codes" : form.type == .m3u ? s.t("M3U playlist", "Lista M3U") : "Stalker / MAC"
            var list: [Item] = []
            if id != nil, model.hasAccount {
                list.append(.info("type", s.t("Type", "Tipo"), typeName))
            } else {
                list.append(.action("type", s.t("Type", "Tipo"), subtitle: typeName) {
                    form.setType(form.type == .xtream ? .m3u : form.type == .m3u && !model.hasAccount ? .stalker : .xtream, deviceMac: model.deviceMac)
                })
            }
            list.append(field("name", optional: true))
            if form.type == .xtream {
                list += [field("server"), field("user"), field("pass")]
            } else if form.type == .stalker {
                list += [field("server"), field("user", subtitle: s.t("Give this MAC to your provider so they can activate it, or enter the one they gave you.", "Dá este MAC ao teu fornecedor para ele o ativar, ou escreve o que ele te deu.")), field("serial", optional: true), field("device", optional: true), field("device2", optional: true), field("signature", optional: true)]
            } else {
                list.append(field("url"))
            }
            list.append(field("epg", optional: true))
            let hint = model.hasAccount ? s.t("Saved in the account (on every TV)", "Fica na conta (em todas as TVs)") : s.t("Only on this TV", "Só nesta TV")
            list.append(.action("save", saving ? s.t("Saving…", "A gravar…") : s.t("Save", "Guardar"), subtitle: hint) {
                guard !saving else { return }
                saving = true
                Task {
                    let error = await model.savePlaylist(id: id, form: form)
                    saving = false
                    if let error {
                        model.showToast(error)
                    } else {
                        model.showToast(s.t("Playlist saved", "Lista guardada"))
                        onClose()
                    }
                }
            })
            return list

        // Várias listas de favoritos (desligado por defeito): ligar e, ligado, as listas da lista aberta.
        case .favoriteLists:
            var list: [Item] = [
                .toggle(FavoriteLists.onKey, s.r("favorite_lists"), prefs.favoriteListsOn, subtitle: s.r("favorite_lists_sub")) {
                    model.setPref(FavoriteLists.onKey, .bool($0))
                },
            ]
            guard prefs.favoriteListsOn, let playlist = model.content?.playlist else { return list }
            let lists = model.favoriteLists
            if !lists.isEmpty { list.append(.header("h", playlist.name)) }
            for l in lists {
                list.append(.nav("l:" + l.id, l.name, value: "\(l.keys.count)", to: .favoriteListOptions(l.id)))
            }
            if lists.count < FavoriteLists.maxLists {
                list.append(.action("new", s.r("favorite_list_new"), subtitle: s.r("favorite_list_new_sub")) { model.addFavoriteList() })
            }
            return list

        case .favoriteListOptions(let id):
            guard let l = model.favoriteLists.first(where: { $0.id == id }) else { return [] }
            return [
                .nav("rename", s.r("favorite_list_rename"), value: l.name, to: .favoriteListName(id)),
                .action("delete", confirm == "delete" ? s.r("press_again_to_confirm") : s.r("favorite_list_delete"), subtitle: s.r("favorite_list_delete_sub")) {
                    if confirm == "delete" {
                        confirm = nil
                        model.removeFavoriteList(id)
                        back()
                    } else {
                        confirm = "delete"
                    }
                },
            ]

        case .settingsGate, .parentalGate, .signOutGate, .newPin, .userAgent, .extraEpg, .channelName, .epgSearchOther, .groupsOrder, .channelsOrder, .formField, .report,
             .backupChannels, .backupChannelPick, .favoriteListName:
            return []
        }
    }

    /// Escolheu-se um valor de uma definição (ver [spec]), ou um tema.
    private func choose(_ key: String, _ value: JSON?) {
        // O AFR são duas chaves: "afr" (o ligado/desligado que as versões antigas leem) e o modo.
        if key == "afr" { model.setPrefs(Prefs.afrModeValues(value?.string ?? Prefs.AfrMode.off)) } else { model.setPref(key, value) }
    }

    private func choose(theme: String) {
        for (key, value) in Prefs.Themes.saves(theme) { model.setPref(key, .string(value)) }
    }

    /// "Canal do guia" e "Logótipo do canal" (só com conta), como no Android.
    private func guideItems(_ channel: Channel) -> [Item] {
        guard model.hasAccount else {
            return [.action("epg", s.t("Guide channel", "Canal do guia"), subtitle: s.t("Needs a GOAT account", "Precisa de conta GOAT")) {}]
        }
        let mapping = model.epgMappings[channel.key]
        let choice = model.channelLogoChoice(channel)
        let logoValue = choice == nil ? s.t("Automatic", "Automático") : (choice!.isEmpty ? s.t("From the playlist", "Da lista") : s.t("Chosen", "Escolhido"))
        return [
            .nav("epg", s.t("Guide channel", "Canal do guia"), value: mapping.map(guideLabel) ?? s.t("Playlist's guide", "Guia da lista"),
                 to: .epgPick(channel.key, false, channel.name)),
            .nav("logo", s.t("Channel logo", "Logótipo do canal"), value: logoValue, to: .epgPick(channel.key, true, channel.name)),
        ]
    }

    private func guideLabel(_ m: EpgMapping) -> String {
        let name = m.guideName ?? m.channelId ?? ""
        guard let c = m.country, !c.isEmpty else { return name }
        return "\(name) (\(c.uppercased()))"
    }

    private func logoSourceLabel(_ source: String) -> String {
        switch source {
        case Prefs.LogoSource.playlist: return s.t("From the playlist", "Da lista")
        case Prefs.LogoSource.guide: return s.t("From each channel's guide", "Do guia de cada canal")
        default: return countryName(source)
        }
    }

    private func countryName(_ code: String) -> String {
        s.locale.localizedString(forRegionCode: code.uppercased()) ?? code.uppercased()
    }

    private var loadingItem: Item { .info("loading", s.t("Loading…", "A carregar…"), "") }

    /// As páginas que dependem do servidor do guia.
    private func remoteItems(_ p: Page) -> [Item] {
        let prefs = model.prefs
        switch p {
        case .epgPick(let key, let logo, let query):
            guard let ch = model.content?.byKey[key] else { return [] }
            let mapping = model.epgMappings[key]
            let choice = model.channelLogoChoice(ch)
            func usable(_ g: EpgGuideChannel) -> Bool { !logo || g.icon != nil }
            func chosen(_ country: String?, _ g: EpgGuideChannel) -> Bool {
                logo ? choice == g.icon : (mapping?.country == country && mapping?.channelId == g.id)
            }
            func choose(_ country: String, _ g: EpgGuideChannel) {
                if logo {
                    model.setChannelLogo(ch, g.icon)
                    popToCurrent()
                } else {
                    Task { if await model.setEpgMapping(ch, country: country, guide: g) { popToCurrent() } }
                }
            }
            var list: [Item] = []
            if logo {
                list.append(.check("auto", s.t("Automatic", "Automático"), choice == nil, subtitle: logoSourceLabel(prefs.logoSource)) {
                    model.setChannelLogo(ch, nil)
                    popToCurrent()
                })
                list.append(.logoCheck("playlist", s.t("From the playlist", "Da lista"), choice == "", subtitle: nil, logo: ch.logo) {
                    model.setChannelLogo(ch, "")
                    popToCurrent()
                })
            } else {
                list.append(.check("playlist", s.t("Playlist's guide", "Guia da lista"), mapping == nil,
                                   subtitle: mapping.map { s.t("Using %@", "A usar %@", "\(guideLabel($0))") }) {
                    if mapping != nil { Task { if await model.removeEpgMapping(ch) { popToCurrent() } } }
                })
            }
            guard case .pick(let suggest, let search)? = remote else { return list + [loadingItem] }
            if case .ok(let suggestions) = suggest {
                let usableSuggestions = suggestions.filter { $0.id != nil && $0.country != nil && usable($0) }
                if !usableSuggestions.isEmpty {
                    list.append(.header("hs", s.t("Suggestions", "Sugestões")))
                    for g in usableSuggestions {
                        let subtitle = [g.countryName, g.now].compactMap { $0 }.joined(separator: " · ")
                        let id = "s:\(g.country ?? ""):\(g.id ?? "")"
                        if logo {
                            list.append(.logoCheck(id, g.name ?? g.id ?? "", chosen(g.country, g), subtitle: subtitle, logo: g.icon) { choose(g.country!, g) })
                        } else {
                            list.append(.check(id, g.name ?? g.id ?? "", chosen(g.country, g), subtitle: subtitle) { choose(g.country!, g) })
                        }
                    }
                }
            }
            list.append(.header("hc", s.t("Countries with “%@”", "Países com “%@”", "\(query)")))
            switch search {
            case .error(let message):
                list.append(.info("err", message, ""))
            case .ok(let results):
                let countries = results.compactMap { r -> EpgCountryResult? in
                    var c = r
                    c.channels = r.channels.filter(usable)
                    return c.country != nil && !c.channels.isEmpty ? c : nil
                }
                if countries.isEmpty { list.append(.info("none", s.t("Nothing found for “%@”", "Nada encontrado para “%@”", "\(query)"), "")) }
                for c in countries {
                    let code = c.country!
                    let name = c.countryName ?? code.uppercased()
                    list.append(.nav("c:\(code)", name, value: "\(c.channels.count)", to: .epgCountry(key, logo, code, name, c.channels)))
                }
            }
            list.append(.nav("other", s.t("Search another name", "Procurar outro nome"), to: .epgSearchOther(key, logo)))
            return list

        case .epgCountry(let key, let logo, let country, let name, let matches):
            guard let ch = model.content?.byKey[key] else { return [] }
            let mapping = model.epgMappings[key]
            let choice = model.channelLogoChoice(ch)
            var channels: [EpgGuideChannel]
            if let matches {
                channels = matches
            } else {
                switch remote {
                case .country(.ok(let r))?: channels = r.channels
                case .country(.error(let message))?: return [.info("err", message, "")]
                default: return [loadingItem]
                }
            }
            channels = channels.filter { $0.id != nil && (!logo || $0.icon != nil) }
            var list: [Item] = channels.map { g -> Item in
                if logo {
                    return .logoCheck("g:\(g.id!)", g.name ?? g.id!, choice == g.icon, subtitle: g.now, logo: g.icon) {
                        model.setChannelLogo(ch, g.icon)
                        popToCurrent()
                    }
                }
                return .check("g:\(g.id!)", g.name ?? g.id!, mapping?.country == country && mapping?.channelId == g.id, subtitle: g.now) {
                    Task { if await model.setEpgMapping(ch, country: country, guide: g) { popToCurrent() } }
                }
            }
            if matches != nil {
                list.append(.nav("all", s.t("All channels in %@", "Todos os canais de %@", "\(name)"), to: .epgCountry(key, logo, country, name, nil)))
            }
            if logo {
                list.append(.action("whole", s.t("Use %@'s logos on every channel", "Usar os logótipos de %@ em todos os canais", "\(name)"),
                                    subtitle: s.t("Channels with the same name", "Nos canais com o mesmo nome")) {
                    model.setLogoSource(country)
                    popToCurrent()
                })
            } else {
                list.append(.action("whole", s.t("Use %@'s guide on the whole playlist", "Usar o guia de %@ na lista inteira", "\(name)"),
                                    subtitle: s.t("Channels you changed one by one stay as they are", "Os que mudaste um a um ficam como estão")) {
                    model.applyEpgCountry(country, name: name)
                    popToCurrent()
                })
            }
            return list

        case .logoSource:
            var list: [Item] = [.check(Prefs.LogoSource.playlist, s.t("From the playlist", "Da lista"), prefs.logoSource == Prefs.LogoSource.playlist) {
                model.setLogoSource(nil)
                back()
            }]
            guard model.hasAccount else {
                list.append(.action("account", s.t("By country", "Por país"), subtitle: s.t("Needs a GOAT account", "Precisa de conta GOAT")) {})
                return list
            }
            list.append(.check(Prefs.LogoSource.guide, s.t("From each channel's guide", "Do guia de cada canal"), prefs.logoSource == Prefs.LogoSource.guide,
                               subtitle: s.t("Channels with a guide chosen in GoatTV", "Nos canais com guia escolhido na GoatTV")) {
                model.setLogoSource(Prefs.LogoSource.guide)
                back()
            })
            list.append(.header("hc", s.t("By country", "Por país")))
            switch remote {
            case .countries(.ok(let countries))?:
                for c in countries.filter({ $0.code != nil && $0.channels > 0 }).sorted(by: { ($0.name ?? $0.code!) < ($1.name ?? $1.code!) }) {
                    list.append(.check("k:\(c.code!)", c.name ?? c.code!.uppercased(), prefs.logoSource == c.code) {
                        model.setLogoSource(c.code)
                        back()
                    })
                }
            case .countries(.error(let message))?:
                list.append(.info("err", message, ""))
            default:
                list.append(loadingItem)
            }
            return list

        case .epgCountries:
            switch remote {
            case .countries(.ok(let countries))?:
                return countries.filter { $0.code != nil && $0.channels > 0 }.sorted { ($0.name ?? $0.code!) < ($1.name ?? $1.code!) }.map { c -> Item in
                    let name = c.name ?? c.code!.uppercased()
                    return .action("k:\(c.code!)", name, subtitle: "\(c.channels)") {
                        model.applyEpgCountry(c.code!, name: name)
                        back()
                    }
                }
            case .countries(.error(let message))?:
                return [.info("err", message, "")]
            default:
                return [loadingItem]
            }
        default:
            return []
        }
    }

    /// Os mesmos recursos do formulário do Android (SettingsScreen, Route.PlaylistEdit), em todas as línguas.
    private func fieldTitle(_ key: String) -> String {
        let stalker = form.type == .stalker
        switch key {
        case "name": return s.r("name")
        case "server": return s.r(stalker ? "portal_url" : "server")
        case "user": return s.r(stalker ? "mac_address" : "username")
        case "pass": return s.r("password")
        case "url": return s.r("playlist_url")
        // Os nomes dos campos do portal Stalker ficam como o fornecedor os escreve.
        case "serial": return "Serial"
        case "device": return "Device ID"
        case "device2": return "Device ID 2"
        case "signature": return "Signature"
        default: return s.r("epg_url")
        }
    }

    private func fieldValue(_ key: String) -> String {
        switch key {
        case "name": return form.name
        case "server": return form.server
        case "user": return form.username
        case "pass": return form.password
        case "url": return form.url
        case "serial": return form.serial
        case "device": return form.deviceId
        case "device2": return form.deviceId2
        case "signature": return form.signature
        default: return form.epgUrl
        }
    }

    private func setField(_ key: String, _ value: String) {
        switch key {
        case "name": form.name = value
        case "server": form.server = value
        case "user": form.username = value
        case "pass": form.password = value
        case "url": form.url = value
        case "serial": form.serial = value
        case "device": form.deviceId = value
        case "device2": form.deviceId2 = value
        case "signature": form.signature = value
        default: form.epgUrl = value
        }
    }

    private func trackName(_ tracks: [PlayerEngine.Track], _ id: Int32) -> String? {
        if id < 0 { return s.t("Off", "Desligadas") }
        return tracks.first { $0.id == id }?.name
    }

    /// "j••••@example.com", como no Android.
    static func maskEmail(_ email: String) -> String {
        guard let at = email.firstIndex(of: "@"), at > email.startIndex else { return email }
        return String(email[email.startIndex]) + "••••••" + email[at...]
    }

    // MARK: Opções de cada definição (as mesmas do Android)

    struct Option {
        let value: JSON?
        let label: String
        var swatch: AnyShapeStyle?
    }

    private func pickItem(_ key: String, subtitle: String? = nil) -> Item {
        let sp = spec(key)
        let label = sp.options.first { $0.value == sp.current }?.label
        return .nav(key, sp.title, value: label, subtitle: subtitle, to: .pick(key))
    }

    /// As línguas a escolher, com o nome na língua da app e por ordem alfabética dela (como no Android).
    private func languageOptions() -> [Option] {
        let locale = s.locale
        return Languages.choices.map { (code: $0, name: Languages.displayName($0, locale: s.lang)) }
            .sorted { $0.name.compare($1.name, locale: locale) == .orderedAscending }
            .map { Option(value: .string($0.code), label: $0.name) }
    }

    private func spec(_ key: String) -> (title: String, options: [Option], current: JSON?) {
        let p = model.prefs
        func o(_ v: JSON?, _ label: String, _ swatch: AnyShapeStyle? = nil) -> Option { Option(value: v, label: label, swatch: swatch) }
        func n(_ v: Int) -> JSON? { .number(Double(v)) }
        func after(_ v: Int) -> String { s.t("After %@ s", "Ao fim de %@ s", "\(v)") }
        func refresh(_ h: Int) -> String { h == 0 ? s.t("Every time the app opens", "Sempre que a app abre") : s.t("Every %1$@ h", "De %1$@ em %1$@ h", "\(h)") }
        switch key {
        case "language":
            return (s.r("language"),
                    [o("auto", s.r("language_auto"))] + Strings.languages.map { o(.string($0.code), $0.name) },
                    .string(p.language == "pt" ? "pt-PT" : p.language))
        case "startup":
            return (s.t("When the app opens", "Ao abrir a app"),
                    [o("last", s.t("Last channel", "Último canal")), o("list", s.t("Last channel with the list open", "Último canal com a lista aberta"))],
                    .string(p.startup))
        case "deinterlace":
            return (s.r("deinterlace"),
                    [o("yadif2x", s.r("deinterlace_smooth")), o("yadif", s.r("deinterlace_normal")), o("off", s.r("off"))],
                    .string(p.deinterlace))
        case "idle_stop":
            return (s.r("idle_stop"),
                    [o("off", s.r("off")), o("2h", s.r("idle_stop_2h")), o("4h", s.r("idle_stop_4h")), o("6h", s.r("idle_stop_6h"))],
                    .string(p.idleStop))
        case "hls_quality":
            return (s.r("hls_quality_title"),
                    [o("auto", s.r("auto")), o("best", s.r("hls_quality_best")), o("data_saver", s.r("hls_quality_data_saver")),
                     o("lowest", s.r("hls_quality_lowest"))],
                    .string(p.hlsQuality))
        case "hdr":
            return (s.t("HDR channels", "Canais HDR"),
                    [o("auto", s.t("In HDR when the TV supports it", "Em HDR quando a TV aceita")), o("sdr", s.t("Always in SDR", "Sempre em SDR"))],
                    .string(p.hdr))
        case "back_action":
            return (s.t("Back button in the player", "Botão Voltar no player"),
                    [o("guide", s.t("Opens the TV guide", "Abre o guia TV")), o("exit", s.t("Exits the app", "Sai da app"))],
                    .string(p.backAction))
        case "stream_format":
            return (s.t("Stream format", "Formato do stream"),
                    [o(nil, "Auto"), o("ts", "TS (MPEG-TS)"), o("m3u8", "HLS (m3u8)")],
                    p.streamFormat.map { .string($0) })
        case "buffer":
            return (s.t("Buffer", "Buffer"),
                    [o("auto", s.r("buffer_auto")),
                     o("live", s.t("Live (closest to real time)", "Live (o mais perto do direto)")),
                     o("small", s.t("Small (fast start)", "Pequeno (arranque rápido)")),
                     o("normal", s.t("Normal", "Normal")),
                     o("large", s.t("Large (unstable network)", "Grande (rede instável)"))],
                    .string(p.buffer))
        case "aspect":
            return (s.t("Aspect ratio", "Proporção"),
                    [o("fit", s.t("Fit", "Ajustar")), o("zoom", s.t("Fill (crop)", "Preencher (cortar)")), o("fill", s.t("Stretch", "Esticar"))],
                    .string(p.aspect))
        case "epg_past_hours":
            return (s.r("epg_past"), GuideWindow.pastHours.map { o(n($0), guideDays(s, $0)) }, n(p.epgPastHours))
        case "epg_future_hours":
            return (s.r("epg_future"), GuideWindow.futureHours.map { o(n($0), guideDays(s, $0)) }, n(p.epgFutureHours))
        case "audio_delay_ms":
            return (s.r("audio_delay"),
                    Prefs.audioDelayOptions.map { o(n($0), $0 == 0 ? s.r("off") : String(format: "%+d ms", $0)) },
                    n(p.audioDelayMs))
        case "audio_level":
            return (s.r("audio_level"),
                    [o("off", s.r("off")), o("level", s.r("audio_level_level")), o("night", s.r("audio_level_night"))],
                    .string(p.audioLevel))
        case "audio_voices":
            return (s.r("audio_voices"), [o("off", s.r("off")), o("on", s.r("on"))], .string(p.audioVoices))
        case "reconnect_seconds":
            return (s.t("Reconnect if the stream fails", "Reconectar se a stream falhar"),
                    [o(n(0), s.t("No", "Não"))] + [2, 5, 10, 30].map { o(n($0), after($0)) },
                    n(p.reconnectSeconds))
        case "up_down":
            return (s.t("↑/↓ keys in the player", "Teclas ↑/↓ no player"),
                    [o("zap", s.t("Change channel", "Mudar de canal")), o("list", s.t("Open the list", "Abrir a lista"))],
                    .string(p.upDown))
        case "info_seconds":
            return (s.t("Info when switching", "Informação ao mudar de canal"),
                    [o(n(0), s.t("Don't show", "Não mostrar"))] + [3, 4, 6, 10].map { o(n($0), s.t("%@ seconds", "%@ segundos", "\($0)")) },
                    n(p.infoSeconds))
        case "sort":
            return (s.t("Sort channels", "Ordenar canais"),
                    [o("number", s.t("Playlist order", "Pela ordem da lista")), o("name", s.t("By name (A–Z)", "Por nome (A–Z)"))],
                    .string(p.sort))
        case "panel_width":
            return (s.t("Panel width", "Largura dos painéis"),
                    [o(n(300), s.t("Narrow", "Estreita")), o(n(340), s.t("Normal", "Normal")), o(n(400), s.t("Wide", "Larga")), o(n(460), s.t("Extra wide", "Muito larga"))],
                    n(p.panelWidth))
        case "accent":
            let names: [(String, String)] = [("itv", "GoatTV"), ("violet", s.t("Violet", "Violeta")), ("mint", s.t("Mint", "Menta")),
                                              ("sunset", s.t("Sunset", "Pôr do sol")), ("gold", s.t("Gold", "Dourado")), ("white", s.t("White", "Branco"))]
            return (s.t("Accent colour", "Cor de destaque"),
                    names.map { o(.string($0.0), $0.1, AnyShapeStyle(Theme.accent($0.0))) },
                    .string(p.accent))
        case "outline_color":
            let names: [(String, String)] = [("default", s.r("color_default")), ("white", s.t("White", "Branco")),
                                              ("accent", s.t("Accent colour", "Cor de destaque")),
                                              ("blue", s.t("Blue", "Azul")), ("violet", s.t("Violet", "Violeta")), ("pink", s.t("Pink", "Rosa")),
                                              ("red", s.t("Red", "Vermelho")), ("orange", s.t("Orange", "Laranja")),
                                              ("yellow", s.t("Yellow", "Amarelo")), ("green", s.t("Green", "Verde"))]
            // A amostra mostra o seletor em uso: a cor da barra de luz ou a do contorno ("default" = azul Goat / branco).
            let rail = p.selectorStyle == Prefs.SelectorStyle.rail
            return (s.t("Selector colour", "Cor do seletor"),
                    names.map { o(.string($0.0), $0.1, rail ? AnyShapeStyle(Theme.railColor($0.0, accent: p.accent)) : Theme.outline($0.0, accent: p.accent)) },
                    .string(p.outlineColor))
        case "opening":
            return (s.r("opening"),
                    [o(.string(Prefs.Opening.doors), s.r("opening_doors")), o(.string(Prefs.Opening.through), s.r("opening_through")),
                     o(.string(Prefs.Opening.corner), s.r("opening_corner")), o(.string(Prefs.Opening.oldTv), s.r("opening_old_tv")),
                     o(.string(Prefs.Opening.oldTvSilent), s.r("opening_old_tv_silent")), o(.string(Prefs.Opening.original), s.r("opening_original")),
                     o(.string(Prefs.Opening.off), s.r("opening_off"))]
                        .filter { option in p.afrMode == Prefs.AfrMode.off || Prefs.Opening.withAfr.contains { option.value == JSON.string($0) } },
                    .string(p.openingShown))
        case "guide_style":
            return (s.r("guide_style"),
                    [o(.string(Prefs.GuideStyle.classic), s.r("guide_style_classic")), o(.string(Prefs.GuideStyle.stage), s.r("guide_style_stage"))],
                    .string(p.guideStyle))
        case "guide_color":
            return (s.r("guide_color"),
                    [o(.string(Prefs.GuideColor.black), s.r("guide_color_black")), o(.string(Prefs.GuideColor.grey), s.r("guide_color_grey"))],
                    .string(p.guideColor))
        case "beside_color":
            return (s.r("beside_background"), [o(.bool(false), s.r("guide_color_black")), o(.bool(true), s.r("beside_color"))], .bool(p.besideColor))
        case "selector_style":
            return (s.r("selector_style"),
                    [o(.string(Prefs.SelectorStyle.rail), s.r("selector_rail")), o(.string(Prefs.SelectorStyle.outline), s.r("selector_outline"))],
                    .string(p.selectorStyle))
        case "ui_scale":
            return (s.r("ui_scale"), stride(from: 80, through: 120, by: 5).map { o(n($0), "\($0)%") }, n(p.uiScale))
        case "text_size":
            return (s.t("Text size", "Tamanho do texto"),
                    [o("small", s.t("Small", "Pequeno")), o("normal", s.t("Normal", "Normal")), o("large", s.t("Large", "Grande"))],
                    .string(p.textSize))
        case "glass_blur":
            return (s.r("glass_style"), [o(.bool(true), s.r("glass_frosted")), o(.bool(false), s.r("glass_clear"))], .bool(p.glassBlur))
        case "glass_opacity":
            return (s.t("Glass opacity", "Opacidade do vidro"),
                    stride(from: 0, through: 100, by: 10).map { o(n($0), "\($0)%") },
                    n(p.glassOpacity))
        case "panel_timeout":
            return (s.t("Auto-close panels", "Fechar painéis sozinho"),
                    [10, 15, 30].map { o(n($0), after($0)) } + [o(n(0), s.t("Never", "Nunca"))],
                    n(p.panelTimeout))
        case "epg_refresh_hours":
            return (s.t("Update TV guide", "Atualizar guia"), Prefs.refreshChoices.map { o(n($0), refresh($0)) }, n(p.epgRefreshHours))
        case "playlist_refresh_hours":
            return (s.t("Update playlists", "Atualizar listas"), Prefs.refreshChoices.map { o(n($0), refresh($0)) }, n(p.playlistRefreshHours))
        case "afr":
            return (s.r("afr"),
                    [o(.string(Prefs.AfrMode.off), s.r("off")), o(.string(Prefs.AfrMode.start), s.r("afr_on_start")),
                     o(.string(Prefs.AfrMode.always), s.r("afr_always"))],
                    .string(p.afrMode))
        case "afr_fallback":
            return (s.r("afr_fallback"),
                    [o(.string(Prefs.AfrFallback.none), s.r("off")), o(.string(Prefs.AfrFallback.hz50), "50 Hz"),
                     o(.string(Prefs.AfrFallback.hz5994), "59.94 Hz")],
                    .string(p.afrFallback))
        case "zap_delay_ms":
            return (s.r("zap_delay"),
                    [o(n(Prefs.ZapDelay.auto), s.r("auto")), o(n(Prefs.ZapDelay.off), s.r("off"))] + [1, 2].map { o(n($0 * 1_000), s.r("seconds_short", "\($0)")) },
                    n(p.zapDelayMs))
        case "audio_language":
            return (s.r("audio_language"), [o(.string(""), s.r("auto"))] + languageOptions(), .string(p.audioLanguage))
        case "subtitle_language":
            return (s.r("subtitle_language"), [o(.string(""), s.r("subtitles_off"))] + languageOptions(), .string(p.subtitleLanguage))
        // O aspeto das legendas (as mesmas chaves e opções do Android, ver SettingsCatalog).
        case "subtitle_size", "subtitle_style", "subtitle_position":
            let options = s.subtitleLookOptions(key)
            let current = key == "subtitle_size" ? p.subtitleSize : key == "subtitle_style" ? p.subtitleStyle : p.subtitlePosition
            return (s.r(key), options.map { o(.string($0.value), $0.label) }, .string(current))
        // Os ajustes da imagem (as mesmas chaves e opções do Android, ver SettingsCatalog).
        case "picture_brightness", "picture_contrast", "picture_saturation", "picture_sharpness":
            return (s.r(key), s.pictureOptions(key).map { o(n($0.value), $0.label) }, n(p.pictureValue(key)))
        case "record_padding_before_min", "record_padding_after_min":
            let before = key == "record_padding_before_min"
            return (s.r(before ? "recording_padding_before" : "recording_padding_after"),
                    Prefs.paddingOptions.map { o(n($0), $0 == 0 ? s.r("off") : s.r("minutes", "\($0)")) },
                    n(before ? p.recordPaddingBeforeMin : p.recordPaddingAfterMin))
        case "record_keep_days":
            return (s.r("recording_days"), Prefs.keepDaysOptions.map { o(n($0), $0 == 0 ? s.r("never") : s.r("recording_days_after", "\($0)")) }, n(p.recordKeepDays))
        case "catchup_offset_min":
            let options = (-12...12).map { (h: Int) -> Option in
                o(n(h * 60), h == 0 ? s.r("no_offset") : (h > 0 ? "+" : "−") + "\(abs(h)) h")
            }
            return (s.r("catchup_offset"), options, n(p.catchupOffsetMin))
        case "epg_offset_min":
            let options = stride(from: -180, through: 180, by: 30).map { (m: Int) -> Option in
                let sign = m > 0 ? "+" : (m < 0 ? "−" : "")
                let a = abs(m)
                let label = m == 0 ? s.t("None", "Nenhum") : "\(sign)\(a / 60):\(String(format: "%02d", a % 60))"
                return o(n(m), label)
            }
            return (s.t("Time offset", "Desvio horário"), options, n(p.epgOffsetMin))
        default:
            return (key, [], nil)
        }
    }
}

// MARK: Ao lado da imagem

extension SettingsPanel {
    /// Uma página só de linhas ([items]); as outras têm o seu desenho.
    fileprivate var isRows: Bool {
        switch page {
        case .settingsGate, .parentalGate, .signOutGate, .newPin, .userAgent, .extraEpg, .channelName, .epgSearchOther, .groupsOrder, .channelsOrder, .formField, .report, .backupChannels,
             .backupChannelPick, .favoriteListName: return false
        default: return true
        }
    }

    /// As teclas são das linhas ao lado da imagem, que não têm uma vista cada uma.
    fileprivate var wheels: Bool {
        switch page {
        case .groupsOrder, .channelsOrder: return aside
        default: return aside && isRows
        }
    }

    fileprivate var besidePage: some View {
        ZStack(alignment: .topLeading) {
            Group {
                switch page {
                case .groupsOrder: besideOrder(model.allGroups.map { ($0.id, $0.name) }) { id, delta in model.moveGroup(id, delta) }
                case .channelsOrder(let g): besideOrder(model.groupChannels(g, includeHidden: true).map { ($0.key, $0.name) }) { key, delta in model.moveChannel(g, key, delta) }
                default:
                    if isRows {
                        BesideItems(items: items(page).compactMap(beside), start: pendingFocus ?? focus, root: stack.count < 2,
                                    // Ligação: o veredicto está sempre à vista.
                                    below: page == .connection ? AnyView(NetVerdictCard(st: model.net.state)) : nil, onAt: { reached.id = $0 }, onBack: back)
                    } else {
                        BesideOther {
                            VStack(alignment: .leading, spacing: 14) {
                                heading
                                content.frame(maxHeight: .infinity, alignment: .top)
                            }
                        }
                    }
                }
            }
            .id(page)
            .transition(.opacity)
        }
        .animation(.easeOut(duration: 0.2), value: stack)
    }

    /// Pôr por ordem: OK pega numa linha, ↑ e ↓ levam-na, e OK larga-a.
    private func besideOrder(_ list: [(String, String)], move: @escaping (String, Int) -> Void) -> some View {
        BesideItems(items: list.map { (id, name) -> BesideItem in
            let mine = moving == id
            var row = WheelRow(id: "o:" + id, name: name)
            if mine {
                row.more = s.r("moving")
                row.tile = .sign("arrow.up.arrow.down", brand: true)
            }
            return BesideItem(row: row, about: moving != nil ? "↑ ↓ · OK" : "OK · " + s.r("side_button_move"), act: { moving = mine ? nil : id })
        }, hand: moving.map { id in { (delta: Int) in move(id, delta) } }, onBack: back)
    }

    /// Uma linha das Definições como linha da roda. (Os títulos das secções ficam de fora, como no Android.)
    private func beside(_ item: Item) -> BesideItem? {
        switch item {
        case .header, .netCard: return nil
        case .nav(let id, let title, let value, let subtitle, let to):
            var row = WheelRow(id: id, name: title, more: value.flatMap { $0.isEmpty ? nil : $0 } ?? subtitle, tile: .sign(symbol(id)))
            if page == .root, id == "current", let channel = model.current { row.tile = .logo(model.logo(for: channel), name: channel.name) }
            // Os atalhos: pelo nome deles, sem o número do sítio.
            if page == .sideButtons, let i = Int(id.dropFirst(3)), model.prefs.sideButtons.indices.contains(i) {
                let action = model.prefs.sideButtons[i]
                row.name = SideActions.label(action, model)
                row.tile = .sign(SideActions.symbol(action))
            }
            var out = BesideItem(row: row, about: about(id) ?? subtitle, opens: true, act: { push(to, from: id) })
            if let choices = self.choices(to) {
                (out.chips, out.chosen, out.pick) = choices
            }
            return out
        case .toggle(let id, let title, let on, let subtitle, let change):
            return BesideItem(row: WheelRow(id: id, name: title, more: s.r(on ? "on" : "off"), tile: .toggle(on)), about: subtitle, chips: offOn, chosen: on ? 1 : 0, act: { change(!on) })
        case .eye(let id, let title, let visible, let change):
            return BesideItem(row: WheelRow(id: id, name: title, more: s.r(visible ? "on" : "off"), tile: .sign(visible ? "eye" : "eye.slash"), faint: !visible), chips: offOn,
                              chosen: visible ? 1 : 0, act: { change(!visible) })
        case .check(let id, let title, let checked, let subtitle, let swatch, let pick):
            var row = WheelRow(id: id, name: title, more: subtitle, signs: checked ? ["checkmark"] : [])
            if swatch != nil { row.tile = colour(id) } else if case .sideButtonPick = page, id.hasPrefix("a:") { row.tile = .sign(SideActions.symbol(String(id.dropFirst(2)))) }
            return BesideItem(row: row, about: subtitle, checked: checked, act: pick)
        case .logoCheck(let id, let title, let checked, let subtitle, let logo, let pick):
            return BesideItem(row: WheelRow(id: id, name: title, more: subtitle, tile: .logo(logo.flatMap(URL.init(string:)), name: title), signs: checked ? ["checkmark"] : []), about: subtitle,
                              checked: checked, act: pick)
        case .action(let id, let title, let subtitle, let perform):
            let brand = ["update", "add", "sb:add", "new", "save"].contains(id)
            return BesideItem(row: WheelRow(id: id, name: title, more: subtitle, tile: .sign(symbol(id), brand: brand)), about: id == "sb:add" ? s.r("side_buttons_intro") : subtitle, act: perform)
        case .info(let id, let title, let value):
            return BesideItem(row: WheelRow(id: id, name: title, more: value.isEmpty ? nil : value), about: value)
        case .stat(let id, let title, let value, let subtitle, let icon, _):
            return BesideItem(row: WheelRow(id: id, name: title, more: value.isEmpty ? subtitle : value, tile: .sign(icon)), about: subtitle)
        }
    }

    private var offOn: [Chip] { [Chip(label: s.r("off")), Chip(label: s.r("on"))] }

    /// O que se diz de cada página, em cima da linha que a abre.
    private func about(_ id: String) -> String? {
        guard page == .root else { return nil }
        // (Por extenso, para os testes verem que os textos existem.)
        return switch id {
        case "current": s.r("beside_about_channel")
        case "playback": s.r("beside_about_playback")
        case "picture": s.r("beside_about_picture")
        case "connection": s.r("beside_about_connection")
        case "zapping": s.r("beside_about_zapping")
        case "guide": s.r("beside_about_guide")
        case "appearance": s.r("beside_about_appearance")
        case "channels": s.r("beside_about_channels")
        case "general": s.r("beside_about_general")
        case "lists": s.r("beside_about_lists")
        case "parental": s.r("beside_about_parental")
        case "account": s.r("beside_about_account")
        default: nil
        }
    }

    /// As escolhas de uma página de escolher, para se verem sem a abrir: quais, a que está a valer, e escolher uma.
    private func choices(_ to: Page) -> ([Chip], Int, ((Int) -> Void)?)? {
        switch to {
        case .pick(let key):
            let sp = spec(key)
            return (sp.options.map { Chip(label: $0.label, swatch: $0.swatch) }, sp.options.firstIndex { $0.value == sp.current } ?? -1, { choose(key, sp.options[$0].value) })
        case .theme:
            let all = Prefs.Themes.all
            return (all.map { Chip(label: SideActions.themeName($0, s)) }, all.firstIndex(of: model.prefs.theme) ?? -1, { choose(theme: all[$0]) })
        case .proLineup:
            let all = model.proLineupChoices()
            return ([Chip(label: s.r("off"))] + all.map { Chip(label: ProContent.lineupName($0, s)) }, model.prefs.proLineup.map { (all.firstIndex(of: $0) ?? -2) + 1 } ?? 0,
                    { model.setProLineup($0 == 0 ? nil : all[$0 - 1]) })
        case .backupMode(let id):
            return ([Chip(label: s.r("backup_channel_auto")), Chip(label: s.r("backup_mode_manual"))], model.backupManual(id) ? 1 : 0, { model.setBackupManual(id, $0 == 1) })
        default: return nil
        }
    }

    /// A amostra de uma cor da página de escolher uma (a linha "o3" é a quarta).
    private func colour(_ id: String) -> WheelTile? {
        guard case .pick(let key) = page, let i = Int(id.dropFirst()) else { return nil }
        let options = spec(key).options
        guard options.indices.contains(i), let name = options[i].value?.string else { return nil }
        return .colour(UIColor(Theme.accentStart(name)), UIColor(Theme.accentEnd(name)))
    }

    /// O símbolo de uma linha, que nos outros temas só tem nome.
    private func symbol(_ id: String) -> String {
        if let icon = icon(id) { return icon }
        switch id {
        case "panel_style", "accent", "outline_color", "guide_color", "subtitle_style": return "paintpalette.fill"
        case "beside_color": return "drop.halffull"
        case "language", "audio_language", "subtitle_language", "countries", "epgcountry": return "globe"
        case "ui_scale", "panel_width", "aspect": return "aspectratio"
        case "text_size", "subtitle_size": return "textformat.size"
        case "subtitle_position", "subs": return "captions.bubble.fill"
        case "side_buttons", FavoriteLists.onKey: return "star.fill"
        case "guide_style", "epg", "epg_now", "epgextra", "epg_past_hours", "epg_future_hours": return "calendar"
        case "opening": return "play.circle"
        case "panel_timeout", "idle_stop", "epg_offset_min", "catchup_offset_min", "reconnect_seconds", "audio_delay_ms", "zap_delay_ms", "history": return "clock"
        case "epg_refresh_hours", "playlist_refresh_hours", "reload", "version", "resetorder": return "arrow.clockwise"
        case "buffer": return "square.stack.3d.down.right"
        case "hls_quality": return "dial.medium"
        case "audio_level", "audio_voices": return "waveform"
        case "logo_source", "sort", "logo", "name", "channels", "groups", "backupchannels": return "list.number"
        case "startup": return "tv"
        case "back_action", "logout": return "arrow.uturn.backward"
        case "audio": return "speaker.wave.2.fill"
        case "info", "licenses", "teletext": return "info.circle"
        case "net", "probe": return "wifi"
        case "up_down", "reorder", "up", "down": return "arrow.up.arrow.down"
        case "setpin", "changepin", "removepin", "locked", "lockedch", "lockch": return "lock.fill"
        case "add", "sb:add", "new": return "plus"
        case "save", "use": return "checkmark"
        case "delete", "remove", "epgextraoff": return "trash"
        case "edit", "rename", "change": return "pencil"
        case "pro": return "tv"
        case "playlist": return "list.bullet"
        case "group": return "list.bullet.rectangle"
        default: return id.hasPrefix("p:") || id.hasPrefix("g:") || id.hasPrefix("l:") ? "list.bullet" : "slider.horizontal.3"
        }
    }
}

/// O valor de uma linha da página Ligação em âmbar quando conta um problema (sem ele, a cor da linha).
private struct WarnTint: ViewModifier {
    let on: Bool
    func body(content: Content) -> some View {
        if on { content.foregroundStyle(Theme.warning) } else { content.opacity(0.82) }
    }
}
