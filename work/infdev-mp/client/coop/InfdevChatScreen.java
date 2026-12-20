package coop;

import net.minecraft.unmapped.C_85740840;
import org.lwjgl.input.Keyboard;

final class InfdevChatScreen extends C_85740840 {
    private final TextInput text = new TextInput(Wire.MAX_CHAT_LENGTH, c -> c >= 32 && c < 127);

    @Override public boolean m_47190451() { return false; }
    @Override public void m_41805697() { Keyboard.enableRepeatEvents(true); }
    @Override public void m_47002234() { Keyboard.enableRepeatEvents(false); }

    @Override public void m_93956703(int x, int y, float delta) {
        text.draw(f_11884601::m_09235706, f_11884601::m_27673420, "> ",
            4, f_07021018 - 12, f_05230747 - 8, 0xffffff);
    }

    @Override protected void m_29116903(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            String line = text.text().trim();
            if (key != Keyboard.KEY_ESCAPE && !line.isEmpty()) InfdevClient.get(f_78495264).sendChat(line);
            f_78495264.m_52715402(null);
        } else {
            text.key(character, key);
        }
    }
}
