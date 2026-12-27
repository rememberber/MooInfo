package com.luoboduner.moo.info.ui.form;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import javax.swing.*;
import java.awt.*;

/** High-contrast, theme-aware navigation and page glyphs, independent of legacy SVG fills. */
final class SidebarIconPalette {
    private SidebarIconPalette(){}
    static FlatSVGIcon icon(String path,boolean selected){
        return withTint(path,20,()->tint(selected));
    }
    static FlatSVGIcon pageIcon(String path,int size){
        return withTint(path,size,()->tint(false));
    }
    static FlatSVGIcon positiveStatus(String path,int size){
        return withTint(path,size,()->accessible(new Color(0x159447),background(false)));
    }
    private static FlatSVGIcon withTint(String path,int size,java.util.function.Supplier<Color> color){
        FlatSVGIcon icon=new FlatSVGIcon(path,size,size);
        icon.setColorFilter(new FlatSVGIcon.ColorFilter(original->{
            Color tint=color.get();
            // Preserve the glyph alpha; calculate color at paint time on every theme.
            return new Color(tint.getRed(),tint.getGreen(),tint.getBlue(),original.getAlpha());
        }));
        return icon;
    }
    static Color background(boolean selected){
        Color panel=first("Panel.background","Button.background");
        if(panel==null)panel=Color.WHITE;
        Color value=selected?first("ToggleButton.toolbar.selectedBackground","Button.toolbar.selectedBackground","ToggleButton.selectedBackground"):null;
        if(value==null || value.getAlpha()==0)return panel;
        if(value.getAlpha()<255)return mix(panel,value,value.getAlpha()/255d);
        return value;
    }
    static Color tint(boolean selected){
        Color bg=background(selected);
        Color fg=first("Label.foreground","Button.foreground");
        if(fg==null)fg=luminance(bg)<0.45?Color.WHITE:Color.BLACK;
        Color accent=first("Component.accentColor","Actions.Blue","Component.focusColor");
        if(accent==null)accent=new Color(0x2878D7);
        // A subtle accent tint on unselected glyphs, full accent on selected.
        return accessible(selected?accent:mix(fg,accent,0.30),bg);
    }
    static Color accessible(Color requested,Color bg){
        Color result=new Color(requested.getRed(),requested.getGreen(),requested.getBlue());
        if(contrast(result,bg)>=4.5)return result;
        Color target=contrast(Color.WHITE,bg)>=contrast(Color.BLACK,bg)?Color.WHITE:Color.BLACK;
        for(int step=1;step<=20;step++){
            Color candidate=mix(result,target,step/20d);
            if(contrast(candidate,bg)>=4.5)return candidate;
        }
        return target;
    }
    static double contrast(Color a,Color b){
        double l=luminance(a),r=luminance(b);
        return (Math.max(l,r)+.05)/(Math.min(l,r)+.05);
    }
    private static double luminance(Color c){
        return .2126*channel(c.getRed())+.7152*channel(c.getGreen())+.0722*channel(c.getBlue());
    }
    private static double channel(int c){double v=c/255d;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);}
    private static Color mix(Color a,Color b,double t){
        return new Color((int)Math.round(a.getRed()+(b.getRed()-a.getRed())*t),
                (int)Math.round(a.getGreen()+(b.getGreen()-a.getGreen())*t),
                (int)Math.round(a.getBlue()+(b.getBlue()-a.getBlue())*t));
    }
    private static Color first(String... keys){
        for(String key:keys){Color c=UIManager.getColor(key);if(c!=null)return c;}
        return null;
    }
}
