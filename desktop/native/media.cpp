#include "media.h"

#include <initguid.h>
// (Nos cabeçalhos do mingw, os valores "boolean" e "byte" são o mesmo tipo, e o segundo definia-se duas vezes.)
#define ____FIReference_1_boolean_INTERFACE_DEFINED__
#include <roapi.h>
#include <systemmediatransportcontrolsinterop.h>
#include <windows.media.h>
#include <winstring.h>

#include <atomic>

namespace {

namespace abi = ABI::Windows::Media;
using Pressed = ABI::Windows::Foundation::ITypedEventHandler<abi::SystemMediaTransportControls*, abi::SystemMediaTransportControlsButtonPressedEventArgs*>;

/** Um texto do WinRT enquanto se passa a uma função dele. */
class Text {
  public:
    explicit Text(const std::wstring& s) { WindowsCreateString(s.c_str(), static_cast<UINT32>(s.size()), &h); }
    ~Text() { WindowsDeleteString(h); }
    HSTRING get() const { return h; }

  private:
    HSTRING h = nullptr;
};

/** Carregou-se num dos botões. */
class Handler : public Pressed {
  public:
    explicit Handler(std::function<void(int)> then) : then(std::move(then)) {}

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void** out) override {
        if (id != __uuidof(IUnknown) && id != IID_IAgileObject && id != __uuidof(Pressed)) {
            *out = nullptr;
            return E_NOINTERFACE;
        }
        AddRef();
        *out = static_cast<Pressed*>(this);
        return S_OK;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++count; }
    ULONG STDMETHODCALLTYPE Release() override {
        const ULONG left = --count;
        if (!left) delete this;
        return left;
    }
    HRESULT STDMETHODCALLTYPE Invoke(abi::ISystemMediaTransportControls*, abi::ISystemMediaTransportControlsButtonPressedEventArgs* args) override {
        abi::SystemMediaTransportControlsButton button;
        if (FAILED(args->get_Button(&button))) return S_OK;
        switch (button) {
            case abi::SystemMediaTransportControlsButton_Play: then(MediaKeys::PLAY); break;
            case abi::SystemMediaTransportControlsButton_Pause: then(MediaKeys::PAUSE); break;
            case abi::SystemMediaTransportControlsButton_Stop: then(MediaKeys::STOP); break;
            case abi::SystemMediaTransportControlsButton_Next: then(MediaKeys::NEXT); break;
            case abi::SystemMediaTransportControlsButton_Previous: then(MediaKeys::PREVIOUS); break;
            default: break;
        }
        return S_OK;
    }

  private:
    virtual ~Handler() = default;
    std::function<void(int)> then;
    std::atomic<ULONG> count{1};
};

}  // namespace

struct MediaKeys::Inside {
    Com<abi::ISystemMediaTransportControls> controls;
    Com<abi::ISystemMediaTransportControlsDisplayUpdater> display;
    EventRegistrationToken token{};
};

std::unique_ptr<MediaKeys> MediaKeys::create(HWND window, std::function<void(int)> pressed) {
    RoInitialize(RO_INIT_MULTITHREADED);
    std::unique_ptr<MediaKeys> made(new MediaKeys());
    made->in = std::make_unique<Inside>();
    Inside& in = *made->in;
    Com<ISystemMediaTransportControlsInterop> factory;
    const Text name(L"Windows.Media.SystemMediaTransportControls");
    HRESULT r = RoGetActivationFactory(name.get(), __uuidof(ISystemMediaTransportControlsInterop), reinterpret_cast<void**>(factory.out()));
    if (SUCCEEDED(r)) r = factory->GetForWindow(window, __uuidof(abi::ISystemMediaTransportControls), reinterpret_cast<void**>(in.controls.out()));
    if (FAILED(r) || FAILED(in.controls->get_DisplayUpdater(in.display.out()))) {
        say("no media keys (0x%08lx)", static_cast<unsigned long>(r));
        return nullptr;
    }
    auto* handler = new Handler(std::move(pressed));
    in.controls->add_ButtonPressed(handler, &in.token);
    handler->Release();
    in.controls->put_IsPlayEnabled(true);
    in.controls->put_IsPauseEnabled(true);
    in.controls->put_IsStopEnabled(true);
    in.controls->put_IsNextEnabled(true);
    in.controls->put_IsPreviousEnabled(true);
    return made;
}

MediaKeys::~MediaKeys() {
    if (!in || !in->controls) return;
    in->controls->remove_ButtonPressed(in->token);
    in->controls->put_IsEnabled(false);
}

void MediaKeys::show(State state, const std::wstring& title, const std::wstring& subtitle) {
    in->controls->put_IsEnabled(state != CLOSED);
    in->controls->put_PlaybackStatus(static_cast<abi::MediaPlaybackStatus>(state == CLOSED ? 0 : state == STOPPED ? 2 : state == PLAYING ? 3 : 4));
    if (state == CLOSED) return;
    in->display->put_Type(abi::MediaPlaybackType_Video);
    Com<abi::IVideoDisplayProperties> text;
    if (SUCCEEDED(in->display->get_VideoProperties(text.out()))) {
        text->put_Title(Text(title).get());
        text->put_Subtitle(Text(subtitle).get());
    }
    in->display->Update();
}
