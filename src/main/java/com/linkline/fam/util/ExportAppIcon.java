
package com.linkline.fam.util;

import com.linkline.fam.ui.AppIcon;
import javax.imageio.ImageIO;
import java.io.File;
import java.io.IOException;

public class ExportAppIcon {

    public static void main(String[] args) throws IOException {

        File output = new File("FAM-icon.png");

        ImageIO.write(
            AppIcon.image(256),
            "png",
            output
        );

        System.out.println(
            "Icon exported to: " + output.getAbsolutePath()
        );
    }
}
