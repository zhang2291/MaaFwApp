package com.aliothmoon.maafw.di

import com.aliothmoon.maafw.BuildConfig
import com.aliothmoon.maafw.project.AssetPiPackage
import com.aliothmoon.maafw.project.DefaultProjectRepository
import com.aliothmoon.maafw.project.DescriptionFetcher
import com.aliothmoon.maafw.project.InstalledProjectSource
import com.aliothmoon.maafw.project.PiInstallCoordinator
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.project.ProjectLoader
import com.aliothmoon.maafw.project.ProjectRepository
import com.aliothmoon.maafw.project.ProjectSource
import com.aliothmoon.maafw.project.RemoteTextFetcher
import com.aliothmoon.maafw.project.WelcomeResolver
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val projectModule = module {
    single {
        val context = androidContext()
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        PiInstaller(
            pkg = AssetPiPackage(context),
            versionCode = BuildConfig.VERSION_CODE,
            installIdentity = "${BuildConfig.VERSION_CODE}:${packageInfo.lastUpdateTime}",
            logInclude = BuildConfig.MAFW_PI_LOG_INCLUDE.toList(),
        )
    }
    single { PiInstallCoordinator(get()) }
    single<ProjectSource> { InstalledProjectSource(get()) }
    single { ProjectLoader(get()) }
    single<ProjectRepository> { DefaultProjectRepository(get()) }
    single<RemoteTextFetcher> { DescriptionFetcher.get(androidContext()) }
    single { WelcomeResolver(get()) }
}
