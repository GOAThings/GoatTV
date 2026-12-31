import os
import XCTest

/// Uma volta pela app no simulador com o comando virtual, com um screenshot a cada passo (vão para o
/// .xcresult e o CI publica-os). Usa a lista de demonstração de UITests/Demo, servida pelo runner em :8765.
final class GoatTVUITests: XCTestCase {
    private let app = XCUIApplication()
    private let remote = XCUIRemote.shared
    private var step = 0

    override func setUp() {
        continueAfterFailure = true
        app.launchArguments = arguments()
    }

    /// Os argumentos com que a app abre. O aviso "este canal está sempre a parar" fica desligado: os canais de demonstração são
    /// públicos, param às vezes, e ele ficava com as teclas do teste.
    private func arguments(_ settings: String = "", language: String = "en", locale: String = "en_US") -> [String] {
        ["-UITestPlaylist", "http://127.0.0.1:8765/demo.m3u", "-AppleLanguages", "(\(language))", "-AppleLocale", locale,
         "-UITestSettings", "net_warnings=false" + (settings.isEmpty ? "" : "," + settings)]
    }

    /// A primeira página, de quem ainda não tem conta nem listas. (Sai-se dela para o ecrã principal: fechada à força, a app dizia da vez seguinte que falhou.)
    func testWelcome() {
        for language in ["en", "de"] {
            app.launchArguments = ["-AppleLanguages", "(\(language))"]
            app.launch()
            pause(10); shot("welcome-\(language)")
            press(.right, wait: 1.5); shot("welcome-\(language)-right")
            press(.home, wait: 2)
            app.terminate()
        }
    }

    func testTour() {
        app.launch()
        pause(2); shot("intro")
        pause(14); shot("playing")

        // Zapping e HUD.
        press(.down, wait: 2); shot("zap-card")
        pause(6)
        press(.select, wait: 2); shot("hud")
        press(.menu, wait: 1.5)

        // Lista de canais e de grupos.
        press(.left, wait: 2); shot("channels")
        press(.left, wait: 2); shot("groups")

        // Definições → Listas → Demo → Grupos: o olho.
        guard focusGear() else { return shot("no-gear") }
        press(.select, wait: 2); shot("settings")
        open("lists"); open("p:demo"); shot("playlist")
        open("groups"); shot("groups-eye")
        if focus("g:Entertainment") {
            press(.select, wait: 1.5); shot("entertainment-hidden")
        }
        press(.menu, wait: 1.5)

        // Canais → Movies: esconder um canal.
        open("channels"); shot("channel-groups")
        open("g:Movies"); shot("channels-eye")
        if focus("c:orbit") {
            press(.select, wait: 1.5); shot("orbit-hidden")
        }
        for _ in 0..<5 { press(.menu, wait: 1) }
        pause(1); shot("settings-closed")

        // O grupo escondido já não aparece na lista de grupos.
        press(.left, wait: 2)
        press(.left, wait: 2); shot("groups-after-hide")
        XCTAssertFalse(app.buttons["group:Entertainment"].exists, "Entertainment continua na lista de grupos")
        press(.menu, wait: 1.5)
        if app.buttons["group:Movies"].exists || app.buttons["channel:lumen"].exists { press(.menu, wait: 1.5) }

        // Voltar abre o guia.
        press(.menu, wait: 3); shot("guide")
        press(.down, wait: 1); press(.right, wait: 1.5); shot("guide-moved")
        press(.menu, wait: 2)

        // As definições da reprodução.
        press(.left, wait: 2); press(.left, wait: 2)
        guard focusGear() else { return shot("no-gear-2") }
        press(.select, wait: 2)
        open("playback"); shot("playback")
        // As linhas novas (como no Android TV): o modo do AFR e a língua do áudio.
        open("afr"); shot("afr-modes")
        press(.menu, wait: 1)
        open("audio_language"); shot("audio-languages")
        press(.menu, wait: 1)
        for _ in 0..<2 { press(.menu, wait: 1) }
        press(.down, wait: 10); shot("second-channel")
        press(.select, wait: 2); shot("second-hud")
        press(.menu, wait: 1.5)
        // A passar canais depressa (atraso automático): a informação segue cada tecla, o canal abre onde se parar.
        press(.down, wait: 0.2); press(.down, wait: 0.2); shot("zap-flipping")
        press(.down, wait: 10); shot("zap-settled")

        // A Top Shelf: no ecrã principal com o GoatTV em foco (sem a extensão é a imagem fixa); ↑ e OK abre o canal.
        press(.home, wait: 4)
        let icon = XCUIApplication(bundleIdentifier: "com.apple.PineBoard").icons["GoatTV"]
        for _ in 0..<8 where !(icon.exists && icon.hasFocus) { press(.right, wait: 0.8) }
        pause(15); shot("top-shelf")
        press(.up, wait: 2); shot("top-shelf-card")
        press(.select, wait: 10); shot("opened-from-top-shelf")
    }

    /// Uma lista de 20 000 canais (make-long.py): a lista abre logo no canal a dar, mesmo no fim, e o foco anda linha a
    /// linha sem ela fugir. (Montava todas as linhas de cima: com 58 000 canais a app parava mais de 30 s.)
    func testLongList() {
        app.launchArguments[1] = "http://127.0.0.1:8765/long.m3u"
        app.launch()
        loaded(); shot("long-playing")
        // ↑ dá a volta: do primeiro canal para o último.
        press(.up, wait: 6)
        press(.left, wait: 2); shot("long-last")
        XCTAssertTrue(app.buttons["channel:c20000"].hasFocus, "a lista não abriu no último canal")
        for _ in 0..<30 { press(.up, wait: 0.25) }
        pause(1); shot("long-30-up")
        XCTAssertTrue(app.buttons["channel:c19970"].hasFocus, "o foco perdeu-se a subir")
        XCTAssertFalse(app.buttons["channel:c20000"].exists, "as linhas longe do foco continuam montadas")
        press(.left, wait: 2); shot("long-groups")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// A lista já chegou e o canal dá. (Num Mac lento a primeira vez demora mais de meio minuto.)
    private func loaded() {
        pause(12)
        let loading = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Loading'")).firstMatch
        for _ in 0..<40 where loading.exists { pause(3) }
        pause(12)
    }

    /// As linhas que se podem tocar no ecrã, dos grupos ou dos canais.
    private func seen(_ kind: String) -> [String] {
        // (O tamanho da app, na Apple TV, vem a zero.)
        let screen = CGRect(x: 0, y: 80, width: 1920, height: 920)
        return app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", kind + ":")).allElementsBoundByIndex.filter { $0.exists && screen.contains(CGPoint(x: $0.frame.midX, y: $0.frame.midY)) }.map(\.identifier)
    }

    /// Deslizar depressa no comando leva a lista para longe da linha com foco: as linhas de lá têm de aparecer, e o foco pousar numa delas. (Ficava vazia até se
    /// fechar.) E com o dedo parado em ↓.
    func testRunAheadLists() {
        for (kind, name) in [("channel", "channels"), ("group", "groups")] {
            // (O painel não se fecha sozinho a meio.)
            app.launchArguments = arguments("panel_timeout=0") + ["-ListRun", "6000"]
            app.launchArguments[1] = "http://127.0.0.1:8765/long.m3u"
            app.launch()
            loaded()
            press(.left, wait: 1)
            if kind == "group" { press(.left, wait: 1) }
            shot("\(name)-before")
            pause(9); shot("\(name)-ran-ahead")
            var there = seen(kind)
            print("== \(name) after running ahead: \(there)")
            XCTAssertGreaterThan(there.count, 5, "\(name): the list is empty where it ran to")
            press(.down, wait: 1); press(.down, wait: 1.5); shot("\(name)-two-down")
            there = seen(kind)
            print("== \(name) two further down: \(there)")
            XCTAssertGreaterThan(there.count, 5, "\(name): the list is empty after two presses")
            XCTAssertTrue(there.contains { app.buttons[$0].hasFocus }, "\(name): the selection is not on the screen")
        }
        app.launchArguments = arguments("panel_timeout=0")
        app.launchArguments[1] = "http://127.0.0.1:8765/long.m3u"
        app.launch()
        loaded(); press(.left, wait: 1); press(.left, wait: 2)
        remote.press(.down, forDuration: 5); pause(0.2); shot("held-down")
        pause(2); shot("held-down-later")
        let there = seen("group")
        print("== held down: \(there)")
        XCTAssertGreaterThan(there.count, 5, "holding down leaves the list empty")
    }

    /// O vidro a sério (Definições → Aspeto → Vidro → Real) por cima do vídeo: a lista, o HUD e as Definições.
    func testGlass() {
        app.launch()
        pause(20)
        press(.left, wait: 2); shot("glass-clear")
        press(.left, wait: 2)
        guard focusGear() else { return shot("no-gear") }
        press(.select, wait: 2)
        open("appearance"); open("glass_blur"); shot("glass-options")
        // O Real é a primeira opção.
        for _ in 0..<3 { press(.up, wait: 0.4) }
        press(.select, wait: 2); shot("glass-settings")
        for _ in 0..<4 where !app.buttons["channel:lumen"].exists { press(.menu, wait: 1) }
        pause(2)
        if !app.buttons["channel:lumen"].exists { press(.left, wait: 3) }
        shot("glass-real")
        for _ in 0..<2 { press(.menu, wait: 1.5) }
        press(.select, wait: 2); shot("glass-hud")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// As aberturas até ao canal, 4 vezes mais devagar para as capturas as apanharem a meio.
    func testOpening() {
        for style in ["doors", "through", "corner", "old_tv", "original", "off"] {
            let args = app.launchArguments
            app.launchArguments = args + ["-openingStyle", style, "-openingSlow", style == "original" ? "1" : "4"]
            app.launch()
            for _ in 0..<(style == "off" ? 3 : ["corner", "old_tv"].contains(style) ? 34 : 24) { shot("opening-" + style); pause(0.2) }
            XCTAssertEqual(app.state, .runningForeground, "a app fechou")
            app.terminate()
            app.launchArguments = args
        }
    }

    /// A que entra pelo T, com mais tempo: o canal de demonstração às vezes tarda a arrancar.
    func testOpeningThrough() {
        app.launchArguments += ["-openingStyle", "through", "-openingSlow", "4"]
        app.launch()
        for _ in 0..<70 { shot("opening-through"); pause(0.2) }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// O guia com a imagem em cima (Definições → Aspeto): o clássico, o preto e o cinzento.
    func testGuideLook() {
        app.launch()
        pause(20)
        guide(open: true); shot("guide-classic")
        guide(open: false)
        pickAppearance("guide_style", downs: 1)
        guide(open: true); shot("guide-black")
        press(.down, wait: 1); press(.right, wait: 1.5); shot("guide-black-moved")
        for _ in 0..<2 { press(.up, wait: 0.8) }
        shot("guide-black-groups")
        guide(open: false)
        pickAppearance("guide_color", downs: 1)
        guide(open: true); shot("guide-grey")
        guide(open: false); shot("guide-closed")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Manter ← ou → no guia salta um dia, para a mesma hora; Play volta a agora e uma só vez anda um programa. Em árabe as horas andam na mesma da
    /// esquerda para a direita, e o texto fica fora da imagem (ver as capturas).
    func testGuideDays() {
        app.launch()
        pause(20)
        guide(open: true); shot("days-now")
        hold(.right, 0.8); shot("days-tomorrow"); day("Tomorrow")
        press(.playPause, wait: 1.5); shot("days-now-again"); day("Today")
        hold(.left, 0.8); shot("days-yesterday"); day("Yesterday")
        press(.playPause, wait: 1.5); press(.right, wait: 1.5); shot("days-one-press"); day("Today")
        hold(.right, 2.6); shot("days-end")
        // (O guia da demonstração acaba 42 h depois: de madrugada, isso ainda é amanhã.)
        XCTAssertNotEqual(app.buttons["tvguide"].value as? String, "Today", "manter → não foi até ao fim do guia")
        guide(open: false)
        pickAppearance("guide_style", downs: 1)
        guide(open: true); shot("days-stage")
        hold(.right, 0.8); shot("days-stage-tomorrow"); day("Tomorrow")
        guide(open: false)
        for language in ["ar", "de"] {
            app.terminate()
            app.launchArguments = arguments(language: language, locale: language)
            app.launch()
            pause(20)
            guide(open: true); hold(.right, 0.8); shot("days-\(language)")
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// A procura diz também o que já deu, e OK vê-o do início. Aí, e em direto, o temporizador oferece o fim do programa.
    func testSearchAiredAndSleep() {
        app.launch()
        pause(22)
        guard openHud("more"), choose("more:search") else { return XCTFail("o Mais não abriu") }
        press(.select, wait: 2.5)
        let field = app.textFields.firstMatch
        press(.select, wait: 2.5)
        field.typeText("sintel")
        pause(1.5); press(.menu, wait: 2); shot("aired-found")
        press(.down, wait: 1); shot("aired-first")
        for _ in 0..<34 { press(.down, wait: 0.25) }
        pause(1); shot("aired-last")
        press(.select, wait: 9); shot("aired-playing")
        for _ in 0..<2 {
            guard openHud("more"), choose("more:sleep") else { return XCTFail("o temporizador não abriu") }
            press(.select, wait: 2); shot("sleep-page")
            press(.up, wait: 0.6)
            XCTAssertTrue(app.buttons["more:programme"].exists, "o temporizador não oferece o fim do programa")
            press(.select, wait: 1.2); shot("sleep-said")
            closeHud(); pause(1); shot("sleep-small")
            XCTAssertTrue(app.descendants(matching: .any)["island:small:sleep"].exists, "sem a pequena do temporizador")
            // A segunda vez, em direto: outro canal.
            press(.menu, wait: 4); press(.down, wait: 10)
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// O HUD (OK): abre com um botão escolhido, ↓ mostra os últimos canais vistos (primeiro o de antes: OK, OK vai e volta), ↑ volta
    /// aos botões, o "Mais" regressa ao botão dele e "Canais" abre a lista. Em alemão e em árabe a barra cabe (ver as capturas).
    func testHud() {
        app.launch()
        pause(22)
        press(.select, wait: 2); shot("hud")
        XCTAssertTrue(app.buttons["hud:pause"].hasFocus || app.buttons["hud:channels"].hasFocus, "o HUD abriu sem o foco nos botões")
        press(.menu, wait: 1.5)
        // Mais dois canais, cada um tempo que chegue para contar como visto.
        press(.down, wait: 9); press(.down, wait: 9)
        press(.select, wait: 1.5); press(.down, wait: 1.5); shot("hud-row")
        let before = focusedCard()
        XCTAssertNotNil(before, "↓ não abriu a fila com o foco num cartão")
        press(.right, wait: 1); shot("hud-row-right"); press(.left, wait: 1)
        press(.select, wait: 4); shot("hud-row-changed")
        let left = focusedCard()
        XCTAssertTrue(left != nil && left != before, "a fila não ficou aberta com o canal que se deixou")
        press(.select, wait: 4); shot("hud-row-back")
        XCTAssertEqual(focusedCard(), before, "OK, OK não foi e voltou")
        press(.up, wait: 1.5); shot("hud-buttons")
        XCTAssertNil(focusedCard(), "a fila ficou aberta")
        if focus("hud:more", .right, steps: 8) {
            // Cresce do botão, com o HUD à vista por trás; Voltar e ↓ (para lá da primeira linha) recolhem-no.
            press(.select, wait: 1.5); shot("hud-more")
            XCTAssertTrue(app.buttons["more:favorite"].hasFocus, "o Mais abriu sem foco")
            for _ in 0..<14 { press(.up, wait: 0.3) }
            shot("hud-more-end")
            XCTAssertTrue(app.buttons["more:settings"].hasFocus, "as setas saíram do Mais")
            press(.menu, wait: 1.5)
            XCTAssertTrue(app.buttons["hud:more"].hasFocus, "Voltar do Mais não regressou ao botão")
            press(.select, wait: 1.5); press(.down, wait: 1.5)
            XCTAssertTrue(app.buttons["hud:more"].hasFocus, "↓ do Mais não regressou ao botão")
            XCTAssertFalse(app.buttons["more:favorite"].exists, "o Mais ficou aberto")
        }
        if focus("hud:channels", .left, steps: 8) {
            press(.select, wait: 2.5); shot("hud-channels")
            XCTAssertFalse(app.buttons["hud:channels"].exists, "o HUD ficou aberto por trás da lista")
            press(.menu, wait: 1.5)
        }
        press(.select, wait: 1.5); press(.menu, wait: 1.5); shot("hud-closed")
        XCTAssertFalse(app.buttons["hud:more"].exists, "Voltar não fechou o HUD")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
        for language in ["de", "ar"] {
            app.terminate()
            app.launchArguments = arguments(language: language, locale: language)
            app.launch()
            pause(22); press(.down, wait: 9)
            press(.select, wait: 2); shot("hud-" + language)
            press(.down, wait: 2); shot("hud-row-" + language)
            XCTAssertNotNil(focusedCard(), "↓ não abriu a fila em \(language)")
            press(.up, wait: 1.5)
            if focus("hud:more", .right, steps: 8) { press(.select, wait: 1.5); shot("hud-more-" + language) }
        }
    }

    /// O guia de um canal ao lado da lista (→): abre com o que está a dar escolhido, ↑ ↓ andam nos programas e ← volta ao canal.
    /// Depois em cada tema, em alemão com tudo em grande e em árabe (ver as capturas).
    func testChannelGuide() {
        app.launch()
        pause(22)
        press(.left, wait: 2); press(.right, wait: 2.5); shot("channel-guide")
        XCTAssertTrue(app.buttons["programme:now"].hasFocus, "o guia do canal não abriu no que está a dar")
        for _ in 0..<4 { press(.down, wait: 0.5) }
        pause(1); shot("channel-guide-down")
        XCTAssertFalse(app.buttons["programme:now"].hasFocus, "↓ não andou nos programas")
        for _ in 0..<6 { press(.up, wait: 0.5) }
        pause(1); shot("channel-guide-past")
        press(.left, wait: 1.5)
        XCTAssertTrue(app.buttons["channel:lumen"].hasFocus, "← não voltou ao canal")
        XCTAssertFalse(app.buttons["programme:now"].exists, "o guia do canal ficou aberto")
        // Um canal sem imagens no guia: os logótipos na placa escura.
        press(.down, wait: 0.8); press(.down, wait: 0.8); press(.right, wait: 2.5); shot("channel-guide-logos")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
        let looks = [("outline", "selector_style=outline", "en"), ("shadow", "panel_style=shadow", "en"),
                     ("shadow-white", "panel_style=shadow,white_selector=true", "en"), ("solid", "panel_style=solid", "en"),
                     ("solid-outline", "panel_style=solid,selector_style=outline", "en"),
                     ("large", "ui_scale=120,text_size=large,panel_width=400", "de"), ("ar", "", "ar")]
        for (name, settings, language) in looks {
            app.terminate()
            app.launchArguments = arguments(settings, language: language, locale: language == "en" ? "en_US" : language)
            app.launch()
            pause(22)
            press(.left, wait: 2); press(.right, wait: 2.5); shot("channel-guide-" + name)
            XCTAssertTrue(app.buttons["programme:now"].hasFocus, "o guia do canal não abriu em \(name)")
            press(.down, wait: 1); shot("channel-guide-" + name + "-next")
        }
    }

    /// Os temas: escolhe-se "ao lado da imagem" nas Definições, que ficam na mesma página e na mesma linha já com o desenho dele; e volta-se ao vidro pelas
    /// escolhas por baixo da imagem.
    func testThemes() {
        app.launch()
        pause(26)
        press(.left, wait: 2)
        press(.left, wait: 2)
        guard focusGear() else { return shot("no-gear") }
        press(.select, wait: 2)
        open("appearance"); shot("appearance")
        XCTAssertFalse(app.buttons["list_style"].exists, "a lista dos canais ainda tem uma linha só dela")
        XCTAssertFalse(app.buttons["beside_color"].exists, "o fundo aparece sem ser no tema dele")
        open("panel_style"); shot("themes")
        XCTAssertFalse(app.buttons["theme_island"].exists || app.buttons["theme_top"].exists, "ainda há as listas que saíram")
        // Cada tema refaz as linhas: a escolhida tem de continuar a ser a mesma, senão o OK seguinte escolhia outro.
        for theme in ["shadow", "solid", "glass", "shadow"] {
            // (Logo na direção certa: parado no fim da lista, o painel fechava-se sozinho ao fim de 15 segundos.)
            if focus("theme_\(theme)", theme == "glass" ? .up : .down) { press(.select, wait: 2.5) }
            shot("themes-\(theme)")
            XCTAssertTrue(app.buttons["theme_\(theme)"].hasFocus, "mudar para \(theme) perdeu a linha")
        }
        open("theme_beside"); pause(1.5); shot("themes-beside")
        XCTAssertTrue(app.buttons["theme_beside"].hasFocus, "mudar de tema perdeu a linha")
        press(.menu, wait: 1.5); shot("themes-beside-appearance")
        XCTAssertTrue(app.buttons["panel_style"].hasFocus, "Voltar não regressou à linha do tema")
        press(.right, wait: 1); shot("themes-chips")
        XCTAssertEqual(app.buttons["panel_style"].value as? String, "Beside the picture", "as escolhas não abriram na de agora")
        for _ in 0..<3 { press(.left, wait: 0.4) }
        press(.select, wait: 2); shot("themes-glass-again")
        XCTAssertTrue(app.buttons["panel_style"].hasFocus, "voltar ao vidro perdeu a linha")
        XCTAssertTrue(app.buttons["panel_width"].exists, "o vidro ficou sem a largura dos painéis")
        // E outra vez para o tema: a ilha não volta a dizer o canal, que não mudou.
        open("panel_style"); open("theme_beside"); pause(1)
        for _ in 0..<4 where app.buttons["theme_beside"].exists || app.buttons["panel_style"].exists || app.buttons["appearance"].exists { press(.menu, wait: 1) }
        shot("themes-closed")
        XCTAssertFalse(says("zap"), "a ilha disse outra vez o canal ao mudar de tema")
    }

    /// A ilha está a dizer isto.
    private func says(_ key: String) -> Bool { app.descendants(matching: .any)["island:\(key)"].exists }

    /// A lista ao lado da imagem: abrir, um passo, a correr, o guia de um canal, os grupos, os atalhos, as Definições com as escolhas por baixo da imagem, a cor
    /// do canal à volta, e OK num canal.
    func testLists() {
        app.launchArguments = arguments("list_style=beside,side_buttons=[next_theme|audio|refresh_guide]")
        app.launch()
        pause(26)
        press(.left, wait: 0.1); shot("beside-opening")
        pause(2.5); shot("beside-channels")
        let list = app.buttons["newlist"]
        XCTAssertTrue(list.hasFocus, "a lista não abriu")
        press(.down, wait: 0.05); shot("beside-step")
        pause(1.8); shot("beside-next")
        for _ in 0..<5 { press(.down, wait: 0.01) }
        shot("beside-running")
        for _ in 0..<5 { press(.up, wait: 0.3) }
        press(.right, wait: 0.15); shot("beside-guide-opening")
        pause(2.5); shot("beside-guide")
        XCTAssertTrue(app.buttons["programme:now"].hasFocus, "o guia do canal não abriu no que está a dar")
        press(.down, wait: 0.6); press(.down, wait: 1.5); shot("beside-guide-next")
        for _ in 0..<4 { press(.up, wait: 0.4) }
        pause(1); shot("beside-guide-past")
        press(.left, wait: 1.8); shot("beside-back")
        XCTAssertTrue(list.hasFocus, "← não voltou aos canais")
        press(.left, wait: 0.1); shot("beside-turning")
        pause(2.5); shot("beside-groups")
        press(.down, wait: 0.5); press(.down, wait: 2); shot("beside-groups-next")
        press(.left, wait: 2); shot("beside-shortcuts")
        XCTAssertTrue(list.label.hasPrefix("Settings"), "os atalhos não abriram nas Definições: \(list.label)")
        press(.down, wait: 1.5); shot("beside-shortcuts-own")
        press(.up, wait: 0.8)
        press(.select, wait: 2.5); shot("beside-settings")
        XCTAssertTrue(app.buttons["current"].hasFocus, "as Definições não abriram na primeira linha")
        if choose("appearance", .down) {
            pause(1); shot("beside-settings-appearance")
            press(.select, wait: 2)
        }
        if choose("panel_style", .down) { pause(1.2); shot("beside-appearance") }
        if choose("beside_color", .down) {
            press(.right, wait: 1); press(.right, wait: 1); shot("beside-background")
            XCTAssertEqual(app.buttons["beside_color"].value as? String, "Colour of the channel", "→ não andou nas escolhas")
            press(.select, wait: 1.5); shot("beside-background-colour")
        }
        press(.menu, wait: 0.8)
        if choose("side_buttons", .down) { press(.select, wait: 2); shot("beside-own-shortcuts"); press(.menu, wait: 1.5) }
        XCTAssertTrue(app.buttons["side_buttons"].hasFocus, "Voltar não regressou à linha de onde se veio")
        // Depois de uma página de dentro, Voltar nas escolhas de uma linha sai só delas.
        if choose("beside_color", .up) {
            press(.right, wait: 0.8); press(.menu, wait: 1.2)
            XCTAssertTrue(app.buttons["beside_color"].hasFocus, "Voltar nas escolhas saiu da página")
            XCTAssertNotEqual(app.buttons["beside_color"].value as? String, "Colour of the channel", "Voltar não saiu das escolhas")
        }
        for _ in 0..<3 where !app.buttons["appearance"].exists { press(.menu, wait: 1.2) }
        XCTAssertTrue(app.buttons["appearance"].hasFocus, "Voltar não regressou às Definições")
        press(.menu, wait: 2); shot("beside-settings-closed")
        press(.left, wait: 2.5); shot("beside-colour")
        press(.down, wait: 2); shot("beside-colour-next")
        press(.down, wait: 1.2)
        press(.select, wait: 0.1); shot("beside-leaving")
        pause(1.2); shot("beside-island")
        XCTAssertFalse(list.exists, "a lista não fechou")
        pause(12)
        // Fechar o guia não faz a ilha dizer outra vez o canal.
        guide(open: true); guide(open: false); shot("beside-guide-closed")
        XCTAssertFalse(says("zap"), "a ilha disse outra vez o canal ao fechar o guia")
        pause(3)
        press(.left, wait: 1.5)
        press(.menu, wait: 1.5); shot("beside-closed")
        XCTAssertFalse(list.exists, "Voltar não fechou a lista")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
        for (language, settings) in [("ar", ""), ("de", ",ui_scale=120,text_size=large")] {
            app.terminate()
            app.launchArguments = arguments("list_style=beside,side_buttons=[next_theme|audio]" + settings, language: language, locale: language)
            app.launch()
            pause(26)
            // (Na TV o ecrã não se espelha em árabe.)
            press(.left, wait: 2.5); shot("beside-\(language)")
            press(.right, wait: 2.5); shot("beside-\(language)-guide")
            press(.left, wait: 1.8); press(.left, wait: 2.5); shot("beside-\(language)-groups")
            press(.left, wait: 2); shot("beside-\(language)-shortcuts")
            press(.select, wait: 2.5)
            if choose("appearance", .down) { press(.select, wait: 2); shot("beside-\(language)-appearance") }
            if choose("accent", .down) { press(.right, wait: 1); shot("beside-\(language)-chips") }
        }
    }

    /// As outras páginas do mesmo tema: uma escolha comprida, a ligação, as listas, pôr grupos por ordem, o PIN (que não é só linhas) e as gravações.
    func testBesidePages() {
        app.launchArguments = arguments("list_style=beside")
        app.launch()
        pause(24)
        press(.left, wait: 2); press(.left, wait: 2); press(.left, wait: 1.5); press(.select, wait: 2.5)
        press(.select, wait: 2); shot("page-channel")
        if choose("net", .down) { press(.select, wait: 2.5); shot("page-connection"); press(.menu, wait: 1.5) }
        press(.left, wait: 1.5)
        XCTAssertTrue(app.buttons["current"].hasFocus, "← não voltou à página de antes")
        if choose("playback", .down) {
            press(.select, wait: 2); shot("page-playback")
            press(.select, wait: 1.5); shot("page-playback-off")
            press(.select, wait: 1.5)
            if choose("audio_language", .down) { press(.select, wait: 2); shot("page-languages"); press(.menu, wait: 1.5) }
            XCTAssertTrue(app.buttons["audio_language"].hasFocus, "Voltar de uma escolha não regressou à linha")
            press(.menu, wait: 1.5)
        }
        if choose("lists", .down) {
            press(.select, wait: 2); shot("page-lists")
            if choose("p:demo", .down) { press(.select, wait: 2); shot("page-playlist") }
            if choose("groups", .down) { press(.select, wait: 2); shot("page-groups") }
            if choose("reorder", .up) {
                press(.select, wait: 2); press(.select, wait: 1); shot("page-in-the-hand")
                let id = "o:Movies"
                XCTAssertTrue(app.buttons[id].exists, "a primeira linha não é a dos filmes")
                press(.down, wait: 1); shot("page-moved")
                XCTAssertTrue(app.buttons[id].hasFocus, "a linha não foi com ↓")
                press(.up, wait: 0.8); press(.select, wait: 1); press(.menu, wait: 1.5)
            }
            for _ in 0..<4 where !app.buttons["lists"].exists { press(.menu, wait: 1.2) }
        }
        if choose("parental", .down) {
            press(.select, wait: 1.5); press(.select, wait: 2); shot("page-pin")
            XCTAssertTrue(app.buttons["5"].hasFocus, "o PIN abriu sem foco nas teclas")
            press(.menu, wait: 1.5); press(.menu, wait: 1.5)
        }
        press(.menu, wait: 2)
        // As gravações: grava-se um programa do guia do canal, e desmarca-se.
        press(.left, wait: 2); press(.right, wait: 2.5); press(.down, wait: 1)
        hold(2); shot("page-hold-programme")
        if choose("row:record", .down, steps: 4) { press(.select, wait: 2) }
        shot("page-programme-marked")
        // (Do guia para o canal, e daí para os grupos e os atalhos.)
        press(.left, wait: 1.8); press(.left, wait: 2); press(.left, wait: 1.5); press(.up, wait: 0.8)
        press(.select, wait: 2.5); shot("page-recordings")
        press(.right, wait: 1); shot("page-recordings-chips")
        press(.menu, wait: 1); press(.menu, wait: 2); shot("page-closed")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Um grupo sem canais diz porquê; e com a app a abrir num canal que não dá, a imagem volta ao sítio ao fechar a lista ou as Definições.
    func testBesideEdges() {
        app.launchArguments = arguments("list_style=beside") + ["-UITestSpare", "1"]
        app.launch()
        pause(24)
        press(.left, wait: 2); press(.left, wait: 2)
        for _ in 0..<4 { press(.up, wait: 0.5) }
        press(.select, wait: 2.5); shot("edge-empty")
        press(.left, wait: 1.5); press(.menu, wait: 1); press(.menu, wait: 2)
        press(.up, wait: 12); shot("edge-dead")
        app.terminate()
        app.launch()
        pause(14); shot("edge-dead-start")
        press(.menu, wait: 1.5)
        press(.left, wait: 2.5); shot("edge-dead-list")
        press(.left, wait: 1.5); press(.left, wait: 1.5); press(.select, wait: 2.5); shot("edge-dead-settings")
        for _ in 0..<4 where app.buttons["current"].exists || app.buttons["newlist"].exists { press(.menu, wait: 1.5) }
        pause(1.5); shot("edge-dead-closed")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// A procura e o segundo canal no mesmo tema: a imagem fica ao lado; na procura a linha escolhida é branca, sem caixa à volta; e o segundo canal escolhe-se em
    /// três passos (a lista, o grupo e o canal), em que ← e Voltar recuam um, para a linha de onde se veio.
    func testBesideSearch() {
        app.launchArguments = arguments("list_style=beside")
        app.launch()
        pause(24)
        if openHud("more"), choose("more:search") {
            press(.select, wait: 2.5); shot("search")
            let field = app.textFields.firstMatch
            XCTAssertTrue(field.hasFocus, "a procura abriu sem o foco no campo")
            press(.select, wait: 2.5); shot("search-keyboard")
            field.typeText("me")
            pause(1.5); press(.menu, wait: 2); shot("search-found")
            press(.down, wait: 1); press(.down, wait: 1); shot("search-row")
            for _ in 0..<3 where app.textFields.firstMatch.exists { press(.menu, wait: 1.5) }
            shot("search-closed")
        }
        pause(2)
        if openHud("more"), choose("more:second_channel") {
            press(.select, wait: 2.5); shot("second-playlists")
            XCTAssertTrue(app.buttons["p:demo"].hasFocus, "o segundo canal não abriu nas listas")
            press(.select, wait: 2.5); press(.down, wait: 0.6); press(.down, wait: 1.5); shot("second-groups")
            let group = focusedRow("g:")
            XCTAssertNotNil(group, "a lista não abriu os grupos dela")
            press(.select, wait: 2.5); shot("second-channels")
            XCTAssertNotNil(focusedRow("c:"), "o grupo não abriu os canais dele")
            press(.left, wait: 2)
            XCTAssertEqual(focusedRow("g:"), group, "← não voltou ao grupo de onde se veio")
            press(.select, wait: 2); press(.menu, wait: 2)
            XCTAssertEqual(focusedRow("g:"), group, "Voltar não regressou ao grupo de onde se veio")
            press(.menu, wait: 2)
            XCTAssertTrue(app.buttons["p:demo"].hasFocus, "Voltar dos grupos não regressou às listas")
            press(.select, wait: 2); press(.down, wait: 0.5); press(.down, wait: 0.5); press(.select, wait: 2); press(.down, wait: 0.8)
            press(.select, wait: 10); shot("second-watching")
            // Com vários canais no ecrã a lista é a de sempre.
            press(.select, wait: 1.5); if focus("hud:channels", .left, steps: 8) { press(.select, wait: 2.5) }
            shot("second-list")
            XCTAssertFalse(app.buttons["newlist"].exists, "com dois canais abriu a lista ao lado da imagem")
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// A linha com o foco de uma página ao lado da imagem, se o nome dela começa por [prefix].
    private func focusedRow(_ prefix: String) -> String? {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", prefix)).allElementsBoundByIndex.first { $0.hasFocus }?.identifier
    }

    /// A lista ao lado da imagem em filme (film=true no workflow): o que se mexe só se vê assim.
    func testListsFilm() {
        app.launchArguments = arguments("list_style=beside")
        app.launch()
        pause(24)
        calm(); press(.left, wait: 2)
        press(.down, wait: 1.2); press(.down, wait: 1.2)
        press(.right, wait: 2.5); press(.left, wait: 1.5)
        press(.left, wait: 1.5); press(.left, wait: 1.5); press(.right, wait: 1); press(.right, wait: 1.5)
        press(.down, wait: 1.2)
        calm(); press(.select, wait: 0.01)
        for i in 0..<4 { shot("film-beside-\(i)") }
        pause(3)
        XCTAssertFalse(app.buttons["newlist"].exists, "a lista não fechou")
    }

    /// Espera que a ilha não tenha nada a dizer da ligação (os canais de demonstração são públicos e às vezes param).
    private func calm() {
        let busy = app.descendants(matching: .any)["island:connection"]
        for _ in 0..<40 where busy.exists { pause(1) }
    }

    /// A ilha dos avisos: a sintonizar, um favorito, o temporizador, e o que num teste não acontece (ver IslandDemo), com uma e com duas
    /// pequenas ao lado. As teclas são do cartão que tem botões. Também em alemão e em árabe (ver as capturas).
    func testIsland() {
        app.launch()
        pause(22)
        press(.down, wait: 0.9); shot("island-tuning")
        pause(8)
        press(.select, wait: 1.5)
        if focus("hud:more", .right, steps: 8) {
            press(.select, wait: 1.5); press(.select, wait: 1.2); shot("island-favorite")
            // (Escolher fecha o Mais: abre-se outra vez.)
            if openHud("more"), choose("more:sleep") {
                press(.select, wait: 2); press(.up, wait: 0.5); press(.select, wait: 1.2); shot("island-sleep")
                pause(5); shot("island-sleep-small")
                XCTAssertTrue(app.descendants(matching: .any)["island:small:sleep"].exists, "sem a pequena do temporizador")
            }
        }
        for language in ["en", "de", "ar"] {
            app.terminate()
            app.launchArguments = arguments(language: language, locale: language == "en" ? "en_US" : language) + ["-UITestIsland", "1"]
            app.launch()
            for i in 0..<12 {
                guard app.descendants(matching: .any)["island:d\(i)"].waitForExistence(timeout: i == 0 ? 60 : 12) else {
                    XCTFail("a ilha não mostrou d\(i) em \(language)")
                    break
                }
                pause(1.6); shot("island-\(language)-\(i)")
                // A pergunta com dois botões, um por baixo do outro: o primeiro escolhido, ↓ e → passam ao outro, ↑ volta.
                if i == 4 {
                    XCTAssertTrue(app.buttons["island:button:0"].isSelected, "o cartão não ficou com as teclas")
                    press(.right, wait: 0.5)
                    XCTAssertTrue(app.buttons["island:button:1"].isSelected, "→ não passou ao outro botão")
                    press(.up, wait: 0.5)
                    XCTAssertTrue(app.buttons["island:button:0"].isSelected, "↑ não voltou ao primeiro botão")
                    press(.down, wait: 0.5); shot("island-\(language)-\(i)-other")
                    XCTAssertTrue(app.buttons["island:button:1"].isSelected, "↓ não passou ao botão de baixo")
                }
            }
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Os cantos redondos do leitor em cada tema: a barra com a fila, o som, as legendas, o Mais, o temporizador e o cartão de erro; uma vez
    /// também a barra da pausa, a janela pequena e o ecrã dividido (ver as capturas).
    func testRound() {
        for theme in ["glass", "shadow", "solid"] {
            let look = theme == "glass" ? "" : "panel_style=\(theme),"
            app.terminate()
            app.launchArguments = arguments(look + "hud_recents=true")
            app.launch()
            pause(22); press(.down, wait: 9)
            press(.select, wait: 1.5); press(.down, wait: 1.5); shot("round-\(theme)-row"); press(.up, wait: 1)
            for button in ["audio", "subtitles", "more"] where openHud(button) {
                shot("round-\(theme)-\(button)"); press(.menu, wait: 1.5)
            }
            if openHud("more"), choose("more:sleep") {
                press(.select, wait: 1.5); shot("round-\(theme)-sleep"); press(.menu, wait: 1.5)
            }
            if theme == "glass" {
                closeHud()
                press(.playPause, wait: 3); shot("round-pause"); press(.menu, wait: 4)
                // Outro canal ao lado: a lista, o quarto grupo, o segundo canal.
                if openHud("more"), choose("more:second_channel") {
                    press(.select, wait: 2); press(.select, wait: 2)
                    for _ in 0..<3 { press(.down, wait: 0.4) }
                    press(.select, wait: 2); press(.down, wait: 0.4); press(.select, wait: 10); shot("round-small-window")
                    if openHud("more"), choose("more:layout") {
                        press(.select, wait: 1.5); closeHud(); pause(1); shot("round-split")
                    }
                }
            }
            // Um canal que não abre: o cartão de erro.
            app.terminate()
            app.launchArguments = arguments(look + "last_playlist=demo,last_channel=static,last_channel_at=9999999999999")
            app.launch()
            pause(14); shot("round-\(theme)-error")
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// O controlo parental: um grupo bloqueado abre-se com o PIN, e volta a pedi-lo a quem volta à app muito depois (aqui, 30 segundos). Fica outro canal no
    /// lugar do que estava a dar, com o teclado por cima. Voltar logo não pede nada.
    func testLockedAgain() {
        app.launchArguments = arguments("pin=1234,locked_groups=[demo:Movies]") + ["-RelockSeconds", "30"]
        app.launch()
        pause(18); shot("lock-start")
        press(.left, wait: 2); press(.left, wait: 2)
        // (Os grupos abrem no do canal, "Todos", e o bloqueado é o de baixo.)
        guard focus("group:Movies", .down, steps: 4) else { return }
        press(.select, wait: 2); shot("lock-asks-for-the-group")
        XCTAssertTrue(asksPin, "o grupo abriu sem o PIN")
        // Um PIN que não serve: as bolas ficam vermelhas, a ilha abana a cabeça, e espera por outro.
        for _ in 0..<4 { press(.select, wait: 0.4) }
        pause(0.4); shot("lock-wrong"); pause(1.5)
        XCTAssertTrue(asksPin, "um PIN errado serviu")
        typePin(); pause(1.5); shot("lock-group")
        press(.select, wait: 8); shot("lock-watching")
        XCTAssertFalse(asksPin, "o grupo aberto voltou a pedir o PIN")
        leave(for: 4); shot("lock-back-soon")
        XCTAssertFalse(asksPin, "pede o PIN ao fim de uns segundos")
        leave(for: 34); shot("lock-asks-again")
        XCTAssertTrue(asksPin, "não pede o PIN a quem volta muito depois")
        typePin(); pause(6); shot("lock-watching-again")
        XCTAssertFalse(asksPin, "o PIN certo não abriu o canal")
    }

    /// A app está a pedir o PIN.
    private var asksPin: Bool { app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "pin:")).firstMatch.exists }

    /// 1234, a partir do 5, que é onde o teclado começa.
    private func typePin() {
        for key in [.up, .left, .select, .right, .select, .right, .select, .down, .left, .left, .select] as [XCUIRemote.Button] { press(key, wait: 0.4) }
    }

    /// Sai da app por uns segundos, e volta.
    private func leave(for seconds: Double) {
        press(.home, wait: seconds)
        app.activate()
        pause(6)
    }

    /// Um canal que não abre: primeiro a linha, depois o cartão com o que se passa e o que se pode fazer, com as teclas dele; e muda-se de canal com ele à vista.
    /// (O último da lista: ↑ no primeiro.)
    func testFailed() {
        for language in ["en", "de"] {
            app.terminate()
            app.launchArguments = arguments(language: language, locale: language == "en" ? "en_US" : language) + ["-UITestSpare", "1"]
            app.launch()
            pause(22); press(.up, wait: 1.5); shot("failed-opening-\(language)")
            pause(6); shot("failed-soon-\(language)")
            pause(12); shot("failed-card-\(language)")
            press(.right, wait: 0.8); shot("failed-next-button-\(language)")
            press(.left, wait: 0.5); press(.down, wait: 0.8); shot("failed-below-\(language)")
            pause(15); shot("failed-later-\(language)")
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Os popups da barra: o "Mais" a crescer do botão dele, e as escolhas de uma linha na mesma forma; o áudio, com a barra a passar a ser as escolhas; e as
    /// legendas e a imagem, com o vídeo ao lado. Depois, a meio do movimento (dez vezes mais devagar).
    func testPopups() {
        for language in ["en", "ar", "de"] {
            app.terminate()
            app.launchArguments = arguments(language: language, locale: language == "en" ? "en_US" : language) + ["-HudSeconds", "60"]
            app.launch()
            pause(22); press(.down, wait: 9)
            if openHud("more") {
                shot("pop-more-\(language)")
                XCTAssertTrue(app.buttons["more:favorite"].hasFocus, "o Mais abriu sem ser na primeira linha")
                if choose("more:picture_fit") {
                    press(.select, wait: 1.5); shot("pop-more-aspect-\(language)")
                    XCTAssertTrue(app.buttons["more:fit"].exists, "a proporção não abriu na de agora")
                    press(.up, wait: 0.5); press(.select, wait: 2); shot("pop-more-aspect-changed-\(language)")
                    XCTAssertTrue(app.buttons["hud:more"].hasFocus, "escolhida a proporção, o Mais não se recolheu")
                }
            }
            if openHud("more"), choose("more:picture_fit") {
                press(.select, wait: 1.5); if choose("more:fit", .down) { press(.select, wait: 2) }
            }
            if openHud("audio") {
                shot("pop-audio-\(language)")
                // (Na TV o ecrã não se espelha em árabe.)
                if choose("bar:delay", .right) {
                    press(.select, wait: 1.5); shot("pop-audio-delay-\(language)")
                    XCTAssertTrue(app.buttons["bar:delay0"].exists, "o atraso do som não abriu no de agora")
                    press(.menu, wait: 1.2)
                    XCTAssertTrue(app.buttons["bar:delay"].exists, "Voltar do atraso não regressou às faixas")
                }
                press(.menu, wait: 1.5)
                XCTAssertTrue(app.buttons["hud:audio"].hasFocus, "Voltar do áudio não regressou ao botão")
            }
            if openHud("subtitles") {
                pause(0.8); shot("pop-subtitles-\(language)")
                if choose("room:subtitle_size", .down) {
                    press(.right, wait: 1); shot("pop-subtitles-size-\(language)")
                    press(.left, wait: 0.8)
                }
                press(.menu, wait: 2); shot("pop-subtitles-back-\(language)")
                XCTAssertTrue(app.buttons["hud:subtitles"].hasFocus, "Voltar das legendas não regressou ao botão")
            }
            if openHud("more"), choose("more:picture") {
                press(.select, wait: 2.5); shot("pop-picture-\(language)")
                XCTAssertTrue(app.buttons["room:picture_brightness"].exists, "a imagem não abriu")
                press(.menu, wait: 2)
            }
            closeHud()
        }
        for (button, at) in [("more", [0.4, 1.2, 2.4]), ("audio", [0.6, 1.6, 3]), ("subtitles", [1, 2.5, 4])] {
            app.terminate()
            app.launchArguments = arguments() + ["-PopSlow", "10"]
            app.launch()
            pause(22); press(.down, wait: 9)
            guard !app.buttons["hud:more"].exists else { continue }
            press(.select, wait: 1.5)
            guard focus("hud:\(button)", .right, steps: 8) else { continue }
            press(.select, wait: 0)
            var gone = 0.0
            for time in at {
                pause(time - gone); gone = time
                shot("pop-moving-\(button)-\(time)")
            }
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Os menus que saem de uma linha mantendo OK (um canal da lista clássica e da nova, um programa do guia, o próprio vídeo), com as listas de favoritos;
    /// os números do canal no canto da imagem; e os canais de reserva na ilha: pegar num, mudá-lo de sítio, tirá-lo e juntar outro.
    func testHoldMenus() {
        for style in ["classic", "beside"] {
            app.terminate()
            app.launchArguments = arguments("favorite_lists_on=true,list_style=\(style)") + ["-UITestSpare", "1"]
            app.launch()
            pause(22); press(.left, wait: 3)
            hold(2.5); shot("hold-channel-\(style)")
            guard app.buttons["row:favorite"].exists || app.buttons["row:add"].exists else {
                XCTFail("manter OK na lista \(style) não abre o menu do canal")
                continue
            }
            // (Largar OK não é carregar na primeira linha.)
            if choose("row:favorite", .down, steps: 6) { press(.select, wait: 1.5); shot("hold-lists-\(style)") }
            XCTAssertTrue(app.buttons["row:main"].exists, "as listas de favoritos não abriram")
            if style == "classic", choose("row:new", .down, steps: 4) { press(.select, wait: 1.5); shot("hold-new-list") }
            press(.menu, wait: 1); press(.menu, wait: 1.5); shot("hold-closed-\(style)")
            XCTAssertFalse(app.buttons["row:favorite"].exists, "Voltar não fechou o menu do canal")
            press(.down, wait: 1); shot("hold-focus-back-\(style)")
            press(.menu, wait: 1.5)
        }
        pause(7)
        // O vídeo, um programa do guia, os números e os canais de reserva.
        hold(2); shot("hold-video")
        XCTAssertTrue(app.buttons["row:favorite"].exists, "manter OK no vídeo não abre o menu do canal")
        press(.menu, wait: 1.5)
        pause(7); guide(open: true); press(.right, wait: 1.5)
        hold(2); shot("hold-programme")
        if app.buttons["row:record"].exists { press(.menu, wait: 1.5) }
        guide(open: false); pause(7)
        if openHud("more"), choose("more:settings") {
            press(.select, wait: 2.5); press(.select, wait: 2)
            if choose("info", .down) { press(.select, wait: 4); shot("numbers") }
            press(.down, wait: 1); press(.right, wait: 0.6); press(.select, wait: 2); shot("numbers-all")
            press(.down, wait: 0.5); press(.down, wait: 1); shot("numbers-further")
            press(.menu, wait: 2); shot("numbers-small")
            pause(8); shot("numbers-gone")
        }
        if openHud("more"), choose("more:backup") {
            press(.select, wait: 4); shot("sources")
            XCTAssertTrue(app.buttons["sources:0"].exists || app.buttons["sources:button:0"].exists, "os canais de reserva não abriram")
            if app.buttons["sources:0"].exists { press(.down, wait: 1) }
            press(.select, wait: 3); shot("sources-add")
            press(.down, wait: 0.6); press(.down, wait: 0.6); press(.select, wait: 2); shot("sources-added")
            press(.up, wait: 0.6); press(.up, wait: 0.6); press(.select, wait: 1); shot("sources-in-the-hand")
            press(.down, wait: 1); press(.select, wait: 1); shot("sources-moved")
            hold(2); shot("sources-taken-out")
            press(.menu, wait: 2)
            XCTAssertFalse(app.buttons["sources:0"].exists, "Voltar não fechou os canais de reserva")
        }
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Mantém OK carregado.
    private func hold(_ wait: Double) {
        remote.press(.select, forDuration: 1.1)
        pause(wait)
    }

    /// O dia em que o guia está.
    private func day(_ name: String, line: UInt = #line) { XCTAssertEqual(app.buttons["tvguide"].value as? String, name, "o dia do guia", line: line) }

    /// Gravar um programa que já deu, de um fornecedor que só deixa uma ligação (o canal do relógio, ver live-channels.py; o workflow põe-no na lista
    /// quando este teste é pedido): já, quanto falta e o fim; outro para quando ninguém estiver a ver, na lista das gravações; e apagar as antigas.
    func testAired() {
        app.launch()
        pause(20)
        press(.up, wait: 1); press(.up, wait: 9); shot("aired-channel")
        guard record("now") else { return }
        press(.select, wait: 4); shot("aired-recording")
        XCTAssertFalse(app.buttons["tvguide"].exists, "o guia ficou aberto")
        XCTAssertFalse(app.buttons["island"].exists, "a pergunta ficou à vista")
        let percent = app.staticTexts.matching(NSPredicate(format: "label ENDSWITH ' %'")).firstMatch
        XCTAssertTrue(percent.waitForExistence(timeout: 15), "não diz quanto falta")
        pause(20); shot("aired-further")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Recording saved'")).firstMatch.waitForExistence(timeout: 260), "não acabou de gravar")
        shot("aired-saved")
        press(.select, wait: 9); shot("aired-watching-again")
        XCTAssertFalse(percent.exists, "o ecrã de parado ficou")
        // Outro, mais tarde.
        guard record("later") else { return }
        press(.right, wait: 0.6); press(.select, wait: 1.5); shot("aired-later-said")
        // O foco volta ao guia, onde se estava.
        press(.left, wait: 1.2); shot("aired-back-in-the-guide")
        XCTAssertTrue(app.buttons["tvguide"].hasFocus, "o guia ficou sem o foco")
        guide(open: false)
        pause(8)
        press(.left, wait: 2); press(.left, wait: 2)
        let recordings = app.buttons["recordings"]
        for _ in 0..<3 where !(recordings.hasFocus || app.buttons["gear"].hasFocus) { press(.left, wait: 0.6) }
        for _ in 0..<3 where !recordings.hasFocus { press(.up, wait: 0.5) }
        press(.select, wait: 2.5); shot("aired-list")
        let rows = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'aired:'"))
        XCTAssertEqual(rows.count, 1, "o que espera não está na lista")
        // Vê-se o que se gravou: ninguém usa a ligação, e o outro começa.
        press(.down, wait: 1); press(.select, wait: 14); shot("aired-played")
        press(.menu, wait: 4); shot("aired-after")
        pickRecordingDays()
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// No guia, a gravação do penúltimo programa que já deu no canal a dar; false se não perguntou.
    private func record(_ name: String) -> Bool {
        guide(open: true)
        for _ in 0..<(name == "now" ? 3 : 5) { press(.left, wait: 0.9) }
        shot("aired-\(name)-programme")
        hold(1.5); shot("aired-\(name)-menu")
        XCTAssertFalse(app.buttons["row:series"].exists, "um que já deu não tem série")
        guard choose("row:record", .down, steps: 2) else { return false }
        press(.select, wait: 2.5); shot("aired-\(name)-question")
        // (Com o guia por trás, as teclas são da pergunta.)
        guard app.buttons["island"].exists, app.buttons["island"].hasFocus else {
            XCTFail("não perguntou se é já, ou não tem as teclas")
            return false
        }
        return true
    }

    private func pickRecordingDays() {
        for _ in 0..<4 where app.buttons["recordings-panel"].exists { press(.menu, wait: 1.5) }
        pause(6)
        press(.left, wait: 2); press(.left, wait: 2)
        guard focusGear() else { return shot("no-gear") }
        press(.select, wait: 2)
        open("playback"); open("record_keep_days"); shot("aired-days")
        press(.down, wait: 0.5); press(.down, wait: 0.5); press(.select, wait: 2); shot("aired-days-chosen")
    }

    /// Abre a barra, se for preciso, e carrega num botão dela.
    private func openHud(_ button: String) -> Bool {
        if !app.buttons["hud:more"].exists { press(.select, wait: 1.5) }
        guard focus("hud:\(button)", .right, steps: 8) else { return false }
        press(.select, wait: 1.5)
        return true
    }

    /// Anda num popup até estar na linha [id]. (O foco é todo dele: o nome do que o tem é que diz a linha.)
    private func choose(_ id: String, _ direction: XCUIRemote.Button = .up, steps: Int = 16) -> Bool {
        for _ in 0..<steps {
            if app.buttons[id].exists { return true }
            press(direction, wait: 0.4)
        }
        if app.buttons[id].exists { return true }
        XCTFail("o popup não chega a \(id)")
        shot("missing-\(id)")
        return false
    }

    private func closeHud() {
        for _ in 0..<3 where app.buttons["hud:more"].exists { press(.menu, wait: 1.2) }
    }

    /// O cartão da fila do HUD com o foco ("hudcard:" e a chave do canal).
    private func focusedCard() -> String? {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'hudcard:'")).allElementsBoundByIndex.first { $0.hasFocus }?.identifier
    }

    /// Voltar até o guia estar aberto (ou fechado): a informação do canal à vista gasta um Voltar.
    private func guide(open: Bool) {
        let guide = app.buttons["tvguide"]
        for _ in 0..<4 where guide.exists != open { press(.menu, wait: 3) }
        XCTAssertEqual(guide.exists, open, "guia")
    }

    private func pickAppearance(_ key: String, downs: Int) {
        pause(8)
        press(.left, wait: 2)
        press(.left, wait: 2)
        guard focusGear() else { return shot("no-gear") }
        press(.select, wait: 2)
        open("appearance"); open(key)
        for _ in 0..<3 { press(.up, wait: 0.4) }
        for _ in 0..<downs { press(.down, wait: 0.4) }
        press(.select, wait: 2); shot("appearance-\(key)")
        for _ in 0..<5 where app.buttons["guide_style"].exists || app.buttons["appearance"].exists || app.buttons["channel:lumen"].exists || app.buttons["group:Movies"].exists { press(.menu, wait: 1.2) }
        // A informação do canal tem de sair: com ela à vista, Voltar só a esconde.
        pause(8)
    }

    /// Pausar o direto com um canal .ts ao vivo (UITests/Live/live-ts.py): Play/Pausa pausa, ← recua 10 s, OK pausa e
    /// continua, Voltar volta ao direto. Só no workflow timeshift-sim (TIMESHIFT_TEST=1), que serve esse canal.
    func testTimeshift() throws {
        try XCTSkipIf(ProcessInfo.processInfo.environment["TIMESHIFT_TEST"] != "1", "Só com o canal .ts do workflow timeshift-sim")
        app.launchArguments = ["-UITestPlaylist", "http://127.0.0.1:8765/live.m3u", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        pause(25); shot("ts-live")
        XCTAssertNil(behind(), "atrás do direto sem se ter pausado")

        // Play/Pausa: pausa; a gravação continua por trás.
        press(.playPause, wait: 6); shot("ts-paused")
        XCTAssertTrue(app.otherElements["timeshiftBar"].exists, "sem a barra da pausa do direto")
        let paused = behind() ?? -1
        XCTAssertTrue((4...12).contains(paused), "6 s em pausa, mas vai \(paused) s atrás")

        // ← recua 10 s: primeiro por confirmar, depois o salto (o leitor reabre noutro ponto do anel).
        press(.left, wait: 0.5); shot("ts-rewind-pending")
        pause(6); shot("ts-rewound")
        let rewound = behind() ?? -1
        XCTAssertTrue(rewound >= paused + 6, "recuou de \(paused) s para \(rewound) s")

        // OK pausa e OK continua (do mesmo ponto).
        press(.select, wait: 4); shot("ts-paused-again")
        press(.select, wait: 6); shot("ts-resumed")
        let resumed = behind() ?? -1
        XCTAssertTrue(resumed >= rewound + 1 && resumed <= rewound + 10, "depois de 4 s em pausa: \(rewound) s → \(resumed) s")

        // Voltar: de volta ao direto.
        press(.menu, wait: 8); shot("ts-back-live")
        XCTAssertNil(behind(), "ainda atrás do direto depois de Voltar")
        XCTAssertFalse(app.otherElements["timeshiftBar"].exists, "a barra ficou no ecrã no direto")

        // Gravar agora (OK → Gravar): copia do anel desta ligação; o leitor e a gravação usam a mesma (o servidor conta as
        // ligações e o workflow falha com mais de uma).
        press(.select, wait: 2)
        if focusHud("hud:record") { press(.select, wait: 4) }
        shot("rec-started")
        XCTAssertTrue(recPill.waitForExistence(timeout: 8), "sem a pequena da gravação na ilha")
        press(.menu, wait: 14); shot("rec-watching")
        XCTAssertFalse(recPill.exists, "a pequena da gravação não se apagou")

        // Em pausa a gravar: a pequena da gravação volta, ao lado da de quanto se está atrás do direto. Voltar: o direto.
        press(.playPause, wait: 5); shot("rec-paused")
        XCTAssertTrue(recPill.exists, "a pequena da gravação não voltou com a pausa")
        press(.menu, wait: 8)

        // ↓ outro canal a gravar: a ilha pergunta; Voltar fica a gravar neste canal.
        press(.down, wait: 3); shot("rec-switch-card")
        XCTAssertTrue(app.buttons["island:button:0"].isSelected, "sem a pergunta da gravação ao mudar de canal")
        XCTAssertFalse(recPill.exists, "a pequena da gravação ficou com a pergunta")
        press(.menu, wait: 3); shot("rec-kept")
        XCTAssertTrue(recPill.waitForExistence(timeout: 5), "a gravação parou depois de Voltar")

        // O painel das gravações (OK → Mais → Gravações) e ver a gravação, com a barra e o "GRAVADO".
        press(.select, wait: 2)
        if focusHud("hud:more") { press(.select, wait: 1.5) }
        if choose("more:recordings") { press(.select, wait: 3) }
        shot("rec-panel")
        press(.select, wait: 1)
        XCTAssertTrue(app.staticTexts["RECORDED"].waitForExistence(timeout: 5), "a ver a gravação sem o \"RECORDED\"")
        pause(8); shot("rec-playback")
        // Voltar: o direto do canal que se grava, pela mesma ligação.
        press(.menu, wait: 10); shot("rec-back-live")
        XCTAssertFalse(app.staticTexts["RECORDED"].exists, "ainda na gravação depois de Voltar")

        // Parar a gravação (OK → Parar a gravação).
        press(.select, wait: 2)
        if focusHud("hud:record") { press(.select, wait: 4) }
        press(.menu, wait: 3); shot("rec-stopped")
        XCTAssertFalse(recPill.exists, "a pequena da gravação ficou depois de parar")

        // ↓ o canal HLS ao vivo: a pausa do direto com o gravador.
        press(.down, wait: 25); shot("hls-live")
        XCTAssertNil(behind(), "HLS: atrás do direto sem se ter pausado")
        press(.playPause, wait: 8); shot("hls-paused")
        XCTAssertTrue(app.otherElements["timeshiftBar"].exists, "HLS: sem a barra da pausa do direto")
        let hlsPaused = behind() ?? -1
        // O fim da janela do HLS anda aos saltos de um bocado (4 s aqui) e o AVPlayer relê a lista mesmo em pausa: a
        // conta do "atrás" tem essa folga (já se viram 2, 3 e 7 s depois de 10 s em pausa).
        XCTAssertTrue((1...16).contains(hlsPaused), "HLS: 8 s em pausa, mas vai \(hlsPaused) s atrás")
        press(.left, wait: 8); shot("hls-rewound")
        let hlsRewound = behind() ?? -1
        XCTAssertTrue(hlsRewound >= hlsPaused + 5, "HLS: recuou de \(hlsPaused) s para \(hlsRewound) s")
        press(.menu, wait: 8); shot("hls-back-live")
        XCTAssertNil(behind(), "HLS: ainda atrás do direto depois de Voltar")

        // ↓ um MP4 num endereço .ts: não é TS, abre-se diretamente (sem pausa do direto), depois de o gravador
        // largar a ligação.
        press(.down, wait: 20); shot("mp4-direct")
        XCTAssertNil(behind(), "MP4: atrás do direto")
        XCTAssertFalse(app.otherElements["timeshiftBar"].exists, "MP4: com a barra da pausa do direto")
        XCTAssertEqual(app.state, .runningForeground, "a app fechou")
    }

    /// Um canal de cada formato (UITests/Live/make-formats.sh), ↓ até ao último: o workflow lê no registo da app se cada um
    /// tocou (check-formats.py), pelas marcas FORMAT daqui.
    func testFormats() throws {
        try XCTSkipIf(ProcessInfo.processInfo.environment["FORMATS_TEST"] != "1", "Só com os canais do workflow timeshift-sim")
        let url = try XCTUnwrap(URL(string: "http://127.0.0.1:8768/formats.m3u"))
        let names = try String(contentsOf: url, encoding: .utf8).split(separator: "\n").filter { $0.hasPrefix("#EXTINF") }
            .compactMap { $0.split(separator: ",").last.map(String.init) }
        let log = Logger(subsystem: "cc.slokker.goattv", category: "test")
        app.launchArguments = ["-UITestPlaylist", url.absoluteString, "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        for (i, name) in names.enumerated() {
            log.info("FORMAT \(name, privacy: .public)")
            if i == 0 { app.launch() } else { press(.down) }
            pause(i == 0 ? 25 : 16)
            shot("format-\(name)")
            XCTAssertEqual(app.state, .runningForeground, "a app fechou em \(name)")
        }
    }

    /// A pequena da gravação, na ilha.
    private var recPill: XCUIElement { app.descendants(matching: .any)["island:small:recording"] }

    /// Quanto a pequena da pausa do direto diz que vai atrás ("−0:18" → 18), ou nil sem ela (apaga-se 10 s depois de se mexer).
    private func behind() -> Int? {
        let pill = app.descendants(matching: .any)["island:small:behind"]
        guard pill.exists else { return nil }
        let parts = pill.label.dropFirst().split(separator: ":").compactMap { Int($0) }
        return parts.reduce(0) { $0 * 60 + $1 }
    }

    // MARK: Ajudas

    private func pause(_ seconds: Double) {
        Thread.sleep(forTimeInterval: seconds)
    }

    /// Mantém a tecla carregada tantos segundos.
    private func hold(_ button: XCUIRemote.Button, _ seconds: Double) {
        remote.press(button, forDuration: seconds)
        pause(1.5)
    }

    private func press(_ button: XCUIRemote.Button, wait: Double = 0.6) {
        remote.press(button)
        pause(wait)
    }

    /// Anda com o foco ([direction] e depois o contrário) até ao elemento com esse id; false se não chegar.
    @discardableResult
    private func focus(_ id: String, _ direction: XCUIRemote.Button = .down, steps: Int = 25) -> Bool {
        let element = app.buttons[id]
        // Se não está no ecrã, não se carrega em nada (no player, ↑/↓ mudavam de canal).
        guard element.waitForExistence(timeout: 3) else {
            XCTFail("\(id) não existe")
            shot("missing-\(id)")
            return false
        }
        let back: XCUIRemote.Button = direction == .down ? .up : direction == .up ? .down : direction == .left ? .right : .left
        for d in [direction, back] {
            for _ in 0..<steps {
                if element.exists, element.hasFocus { return true }
                press(d, wait: 0.35)
            }
        }
        if element.exists, element.hasFocus { return true }
        XCTFail("Sem foco em \(id)")
        shot("missing-\(id)")
        return false
    }

    /// Um botão da barra do player, que abre na pausa: os outros ficam à direita.
    private func focusHud(_ id: String) -> Bool {
        shot("hud-buttons")
        return focus(id, .right, steps: 7)
    }

    /// O ⚙ na coluna à esquerda dos grupos, por baixo do botão das gravações: ← chega à coluna e ↓ ao ⚙.
    private func focusGear() -> Bool {
        let gear = app.buttons["gear"], recordings = app.buttons["recordings"]
        guard gear.waitForExistence(timeout: 3) else {
            XCTFail("gear não existe")
            return false
        }
        // Da última linha, de propósito: ← tem de chegar à coluna a partir de qualquer grupo.
        for _ in 0..<5 { press(.down, wait: 0.4) }
        shot("last-group")
        for _ in 0..<2 where !(gear.hasFocus || recordings.hasFocus) { press(.left, wait: 0.5) }
        for _ in 0..<4 where !gear.hasFocus { press(.down, wait: 0.35) }
        if gear.hasFocus { return true }
        XCTFail("Sem foco em gear")
        shot("missing-gear")
        return false
    }

    private func open(_ id: String) {
        if focus(id) { press(.select, wait: 1.5) }
    }

    private func shot(_ name: String) {
        step += 1
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = String(format: "%02d-%@", step, name)
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
