package coop;

import net.minecraft.client.Minecraft;
import net.minecraft.unmapped.*;
import org.lwjgl.input.Keyboard;

public final class InfdevConnectScreen extends C_85740840 {
    private static String lastAddress = "";
    private final C_85740840 parent;
    private final TextInput address = new TextInput(260, ClassicAddress::allowed);
    private String status = "";
    private boolean connecting;

    public InfdevConnectScreen(C_85740840 parent) {
        this.parent = parent;
        address.setText(lastAddress);
    }

    @Override public void m_41805697() {
        f_78519977.clear();
        int left = f_05230747 / 2 - 100;
        int top = f_07021018 / 2;
        f_78519977.add(new C_85125467(0, left, top + 16, "Connect"));
        f_78519977.add(new C_85125467(1, left, top + 40, "Cancel"));
        Keyboard.enableRepeatEvents(true);
    }

    @Override public void m_47002234() { Keyboard.enableRepeatEvents(false); }
    @Override public boolean m_47190451() { return false; }

    @Override public void m_93956703(int x, int y, float delta) {
        if (BuildProfile.CURRENT.hasLateJuneLayout())
            Game.call(this, "m_28963996", 0);
        else Game.call(this, "m_28963996");
        int left = f_05230747 / 2 - 100;
        int top = f_07021018 / 2;
        m_50067982(f_11884601, "Multi player", f_05230747 / 2, top - 66, 0xffffff);
        f_11884601.m_27673420("Server address", left, top - 42, 0xe0e0e0);
        m_58083806(left - 1, top - 30, left + 201, top - 10, 0xffa0a0a0, 0xffa0a0a0);
        m_58083806(left, top - 29, left + 200, top - 11, 0xff000000, 0xff000000);
        address.draw(f_11884601::m_09235706, f_11884601::m_27673420,
            "", left + 4, top - 24, 192, 0xffffff, !connecting);
        int statusY = top;
        for (String line : TextInput.wrap(f_11884601::m_09235706, status, f_05230747 - 16, 2)) {
            m_50067982(f_11884601, line, f_05230747 / 2, statusY, connecting ? 0xffffff : 0xff5555);
            statusY += 8;
        }
        super.m_93956703(x, y, delta);
    }

    @Override protected void m_30778170(C_85125467 button) {
        if (button.f_92999450 == 1) cancel();
        else submit();
    }

    @Override protected void m_29116903(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) cancel();
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) submit();
        else if (!connecting) address.key(character, key);
    }

    private void submit() {
        if (connecting) return;
        try {
            ClassicAddress target = ClassicAddress.parse(address.text());
            InfdevClient.get(f_78495264).connect(target, this);
            lastAddress = address.text();
            connecting = true;
            status = "Connecting...";
        } catch (IllegalArgumentException invalid) {
            failed(invalid.getMessage());
        }
    }

    void failed(String message) {
        status = message;
        connecting = false;
    }

    private void cancel() {
        InfdevClient.get(f_78495264).disconnect();
        f_78495264.m_52715402(parent);
    }
}
