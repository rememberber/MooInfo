package com.luoboduner.moo.info.ui.form;
import org.junit.jupiter.api.Test;
import java.awt.Color;
import static org.junit.jupiter.api.Assertions.*;
class SidebarIconPaletteTest {
    @Test void adjustsLowContrastOnLightAndDarkSurfaces(){
        for(Color background:new Color[]{Color.WHITE,new Color(0xF0F0F0),new Color(0x303030),Color.BLACK,new Color(0x777777)}){
            for(Color ink:new Color[]{new Color(0x555555),new Color(0x2878D7),Color.WHITE,Color.BLACK}){
                Color actual=SidebarIconPalette.accessible(ink,background);
                assertTrue(SidebarIconPalette.contrast(actual,background)>=4.5);
            }
        }
    }
    @Test void retainsAlreadyContrastingAccent(){
        Color blue=new Color(0x1450A0);
        assertEquals(blue,SidebarIconPalette.accessible(blue,Color.WHITE));
    }
}
