package com.luoboduner.moo.info.util;
import java.util.Locale;
/** UI language selected during bootstrap; pure helpers never open a user profile. */
public final class I18n {
    private static volatile String language=systemLanguage();
    private I18n() {}
    private static String systemLanguage(){return Locale.getDefault().getLanguage().equals("zh")?"zh":"en";}
    public static void initialize(String choice){language=("zh".equals(choice)||"en".equals(choice))?choice:systemLanguage();}
    public static String language(){return language;}
    public static String text(String english,String chinese){return "zh".equals(language)?chinese:english;}
}
