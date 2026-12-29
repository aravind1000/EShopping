module.exports = function (config) {
  config.set({
    basePath: '',
    frameworks: ['jasmine', '@angular-devkit/build-angular'],
    plugins: [
      require('karma-jasmine'),
      require('karma-chrome-launcher'),
      require('@angular-devkit/build-angular/plugins/karma')
    ],
    port: 4200,
    hostname: 'localhost',
    browsers: ['ChromeHeadless'],
    reporters: ['progress'],
    singleRun: true,
    browserNoActivityTimeout: 60000,
    client: { jasmine: { random: false } }
  });
};
